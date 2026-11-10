import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { Subscription, finalize } from 'rxjs';

import { AssistantAction, AssistantApi, AssistantAnswer } from '../api/assistant-api';
import { EMPTY_FILTERS, Product } from '../models/catalog';
import { AuthService } from './auth-service';
import { CatalogService } from './catalog-service';

export interface AssistantMessage {
  id: number;
  author: 'assistant' | 'user';
  text: string;
  /** Produits proposés en réponse, affichés sous forme de vignettes. */
  products: Product[];
  /** Recherche proposée, ouverte seulement si l'utilisateur clique. */
  action?: AssistantAction;
  at: Date;
}

const WELCOME =
  "Bonjour, je suis l'assistant technique LabEco. Je peux rechercher une molécule par son numéro CAS, comparer des références ou résumer une fiche de données de sécurité.";

const SUGGESTIONS = [
  'Quel solvant pour une analyse HPLC en gradient ?',
  'Compatibilité gants nitrile / acétonitrile',
  'Résumé de la FDS du CHEM-ACN-025',
  'Quelle centrifugeuse pour des tubes de 50 mL ?',
];

/**
 * Assistant technique.
 *
 * Les questions partent d'abord vers l'assistant du serveur (Gemini, qui
 * interroge le catalogue). S'il n'est pas configuré ou ne répond pas, la
 * réponse est produite localement à partir du catalogue — `answer`.
 *
 * Réservé aux comptes connectés, comme côté serveur : chaque question consomme
 * le quota Gemini. La conversation est effacée quand le compte change.
 */
@Injectable({ providedIn: 'root' })
export class AiAssistantService {
  private readonly catalog = inject(CatalogService);
  private readonly api = inject(AssistantApi);
  private readonly auth = inject(AuthService);
  private sequence = 0;
  /** Le serveur a répondu « non configuré » : inutile de le redemander. */
  private remoteDisabled = false;
  /** Question en cours chez le serveur, annulée par `reset`. */
  private request?: Subscription;

  private readonly openSignal = signal(false);
  private readonly messagesSignal = signal<AssistantMessage[]>([this.welcome()]);

  private readonly pendingSignal = signal(false);

  readonly isOpen = this.openSignal.asReadonly();
  /** Une réponse est en cours de rédaction. */
  readonly pending = this.pendingSignal.asReadonly();
  readonly messages = this.messagesSignal.asReadonly();
  readonly suggestions = SUGGESTIONS;
  readonly hasConversation = computed(() => this.messagesSignal().length > 1);
  /** Un visiteur voit l'assistant mais doit se connecter pour l'interroger. */
  readonly canAsk = this.auth.isAuthenticated;

  constructor() {
    // Déconnexion ou changement de compte : la conversation du précédent ne reste pas affichée.
    let owner = this.auth.user()?.id ?? null;
    effect(() => {
      const current = this.auth.user()?.id ?? null;
      if (current !== owner) {
        owner = current;
        untracked(() => this.reset());
      }
    });
  }

  toggle(): void {
    this.openSignal.update((open) => !open);
  }

  open(): void {
    this.openSignal.set(true);
  }

  close(): void {
    this.openSignal.set(false);
  }

  /**
   * Ouvre le panneau depuis la barre de recherche, en posant la saisie en cours.
   * Un visiteur y trouve l'invitation à se connecter, sans question envoyée.
   */
  openWith(query: string): void {
    this.open();
    const text = query.trim();
    if (text && !this.pendingSignal()) {
      this.ask(text);
    }
  }

  /** Nouvelle discussion : efface l'échange et abandonne la réponse attendue. */
  reset(): void {
    this.request?.unsubscribe();
    this.request = undefined;
    this.pendingSignal.set(false);
    // On retente le serveur : sa clé a pu être configurée depuis.
    this.remoteDisabled = false;
    this.messagesSignal.set([this.welcome()]);
  }

  ask(question: string): void {
    const text = question.trim();
    if (!text || this.pendingSignal() || !this.canAsk()) {
      return;
    }
    // L'historique part SANS la question : le serveur la reçoit à part.
    const history = this.messagesSignal()
      .slice(1)
      .map(({ author, text: said }) => ({ author, text: said }));
    this.push({ author: 'user', text, products: [] });

    if (this.remoteDisabled) {
      this.push(this.answer(text));
      return;
    }
    this.pendingSignal.set(true);
    this.request = this.api
      .ask(text, history)
      .pipe(finalize(() => this.pendingSignal.set(false)))
      .subscribe({
        next: (reply) => this.push(this.fromServer(reply)),
        error: (error: unknown) => {
          if (error instanceof HttpErrorResponse && error.error?.code === 'ASSISTANT_DISABLED') {
            this.remoteDisabled = true;
          }
          this.push(this.answer(text));
        },
      });
  }

  private fromServer(reply: AssistantAnswer): Omit<AssistantMessage, 'id' | 'at'> {
    return {
      author: 'assistant',
      text: reply.text,
      products: reply.productSlugs
        .map((slug) => this.catalog.productBySlug(slug))
        .filter((product): product is Product => !!product)
        .slice(0, 3),
      action: reply.action && (reply.action.total ?? 0) > 0 ? reply.action : undefined,
    };
  }

  private welcome(): AssistantMessage {
    return { id: ++this.sequence, author: 'assistant', text: WELCOME, products: [], at: new Date() };
  }

  private push(message: Omit<AssistantMessage, 'id' | 'at'>): void {
    this.messagesSignal.update((messages) => [
      ...messages,
      { ...message, id: ++this.sequence, at: new Date() },
    ]);
  }

  /** Réponse simulée : recherche catalogue + réponse rédigée selon l'intention. */
  private answer(question: string): Omit<AssistantMessage, 'id' | 'at'> {
    const asked = question.toLowerCase();
    const matches = this.catalog.suggest(question, 3);

    if (asked.includes('fds') || asked.includes('sécurité') || asked.includes('securite')) {
      const product = matches[0];
      return {
        author: 'assistant',
        products: matches,
        text: product
          ? `La fiche de données de sécurité de ${product.shortName} (${product.ref}) signale : ${
              product.hazards.length
                ? product.hazards.join(', ')
                : 'aucun pictogramme de danger particulier'
            }. Stockage : ${product.coldChain ?? 'température ambiante, à l’abri de la lumière'}. La FDS complète est téléchargeable depuis la fiche produit.`
          : "Indiquez-moi la référence ou le numéro CAS du produit et je vous résume les points clés de sa fiche de données de sécurité.",
      };
    }

    if (asked.includes('compatib')) {
      return {
        author: 'assistant',
        products: this.catalog.suggest('gants', 2),
        text: "Pour les solvants organiques type acétonitrile ou méthanol, privilégiez des gants nitrile épais conformes EN 374-1 type A, à changer toutes les 30 minutes en cas de contact direct. Les gants d'examen fins EN 455 conviennent uniquement aux manipulations sans contact.",
      };
    }

    if (asked.includes('centrifug')) {
      const centrifuges = this.catalog
        .search({ ...EMPTY_FILTERS, query: 'centrifugeuse' })
        .slice(0, 3);
      return {
        author: 'assistant',
        products: centrifuges,
        text: "Pour des tubes coniques de 50 mL, il faut un rotor oscillant ou un rotor angulaire de grande capacité. La NovaSpin Pro 4R accepte 4 × 100 mL avec le rotor oscillant en option et monte à 15 000 rpm.",
      };
    }

    if (matches.length) {
      // La question a fonctionné comme une recherche : on propose de l'ouvrir.
      // Sans compte : la page de résultats, servie par le serveur, trouverait
      // un autre nombre que ce filtrage local.
      return {
        author: 'assistant',
        products: matches,
        action: { type: 'search', q: question, stockOnly: false, total: null },
        text: `J'ai trouvé ${matches.length} référence${matches.length > 1 ? 's' : ''} correspondant à votre recherche. ${matches[0].shortName} est disponible ${
          matches[0].stockStatus === 'in-stock'
            ? `en stock sous ${matches[0].leadTime}`
            : matches[0].stockStatus === 'average-delay'
              ? `sous ${matches[0].leadTime} en moyenne`
              : 'sur commande'
        }.`,
      };
    }

    return {
      author: 'assistant',
      products: [],
      text: "Je n'ai pas trouvé de référence correspondante. Précisez le numéro CAS, la formule ou l'application visée, ou demandez un devis à nos ingénieurs chimistes qui répondent sous 2 heures ouvrées.",
    };
  }
}
