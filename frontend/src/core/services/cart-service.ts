import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { EMPTY, Observable, Subject, catchError, concatMap, defer, switchMap, tap } from 'rxjs';

import { CartApi, ServerCart, ServerCartLine } from '../api/cart-api';
import { Product } from '../models/catalog';
import { CartLine, CartTotals } from '../models/commerce';
import { AuthService } from './auth-service';
import { CatalogService } from './catalog-service';

/** Copie locale du contenu : affichage immédiat au chargement, secours si le serveur ne répond pas. */
const STORAGE_KEY = 'labeco.cart.v1';
/** Identifiant du panier d'un visiteur sans compte, tiré au hasard par ce navigateur. */
const CART_ID_KEY = 'labeco.cart.id';

/** Franco de port : au-delà, la livraison 48h est offerte. */
export const FREE_SHIPPING_THRESHOLD = 3000;
export const SHIPPING_FEE = 180;
export const VAT_RATE = 0.2;

/** Plafond de cart-service : au-delà, c'est un appel d'offres. */
export const MAX_QUANTITY = 9999;

/**
 * État de l'enregistrement côté serveur :
 * - `local` : rien n'a encore été échangé avec cart-service ;
 * - `synced` : le serveur a le même contenu que l'écran ;
 * - `offline` : le dernier échange a échoué, le panier est gardé sur cet appareil.
 */
export type CartSync = 'local' | 'synced' | 'offline';

type Change = (lines: ServerCartLine[]) => ServerCartLine[];

/**
 * Panier, conservé par cart-service.
 *
 * L'écran ne l'attend jamais : chaque modification s'applique tout de suite
 * ici, puis part au serveur dans une file. La file garde l'ordre des clics
 * (« + », « + », « + » arrivent dans cet ordre), et un échec ne perd rien :
 * le contenu reste sur l'appareil et sera renvoyé en entier au prochain échange.
 *
 * Connecté, c'est le panier du compte, retrouvé sur tous les appareils. Sans
 * compte, c'est celui de ce navigateur ; à la connexion, il rejoint celui du
 * compte.
 */
@Injectable({ providedIn: 'root' })
export class CartService {
  private readonly auth = inject(AuthService);
  private readonly catalog = inject(CatalogService);
  private readonly api = inject(CartApi);

  /**
   * À qui appartient le contenu affiché : « guest » ou « user:<id> ». La copie
   * locale en garde la trace — un panier de compte resté sur l'appareil après
   * l'expiration de la session ne doit pas devenir un panier invité, sinon il
   * serait fusionné une seconde fois à la reconnexion.
   */
  private readonly owner = signal(ownerOf(this.auth.user()?.id ?? null));

  /** Contenu : références et quantités, dans l'ordre d'ajout. Les prix viennent du catalogue. */
  private readonly entries = signal<ServerCartLine[]>(readStorage(this.owner()));

  /** Produits ajoutés, au cas où le catalogue chargé ne les contiendrait pas (encore). */
  private readonly added = new Map<string, Product>();

  private readonly outbox = new Subject<() => Observable<unknown>>();

  /** Le dernier échange a échoué : le prochain renverra le panier entier. */
  private needsResync = false;

  /**
   * Modifications faites pendant un rechargement : appliquées par-dessus la
   * réponse du serveur, qui ne les contient pas encore.
   */
  private replay: Change[] | null = null;

  /** Compte connecté au dernier passage ; undefined avant le premier. */
  private identity: string | null | undefined = undefined;

  readonly sync = signal<CartSync>('local');

  private readonly productsByRef = computed(
    () => new Map(this.catalog.products().map((product) => [product.ref, product])),
  );

  /** Lignes affichables : une référence absente du catalogue (archivée) n'apparaît pas. */
  readonly lines = computed<CartLine[]>(() => {
    const products = this.productsByRef();
    return this.entries().flatMap(({ ref, quantity }) => {
      const product = products.get(ref) ?? this.added.get(ref);
      return product ? [repriceLine({ product, quantity, unitPrice: product.price })] : [];
    });
  });

  readonly count = computed(() => this.lines().reduce((total, line) => total + line.quantity, 0));

  readonly totals = computed<CartTotals>(() => {
    const lines = this.lines();
    const subtotalHt = lines.reduce((total, line) => total + line.unitPrice * line.quantity, 0);
    const listTotal = lines.reduce((total, line) => total + line.product.price * line.quantity, 0);
    const shipping = subtotalHt >= FREE_SHIPPING_THRESHOLD || subtotalHt === 0 ? 0 : SHIPPING_FEE;
    const vat = (subtotalHt + shipping) * VAT_RATE;
    return {
      itemCount: lines.reduce((total, line) => total + line.quantity, 0),
      subtotalHt: round(subtotalHt),
      volumeDiscount: round(listTotal - subtotalHt),
      shipping,
      vat: round(vat),
      totalTtc: round(subtotalHt + shipping + vat),
    };
  });

  constructor() {
    this.outbox.pipe(concatMap((task) => defer(task))).subscribe();
    effect(() => writeStorage(this.owner(), this.entries()));

    // Rechargé à l'ouverture, à la connexion (fusion du panier invité) et
    // vidé à la déconnexion : sur un poste partagé, le suivant ne le voit pas.
    effect(() => {
      const userId = this.auth.user()?.id ?? null;
      untracked(() => this.onIdentity(userId));
    });

    // Un autre onglet a modifié le panier : on reprend son contenu.
    if (typeof window !== 'undefined') {
      window.addEventListener('storage', (event) => {
        if (event.key === STORAGE_KEY) {
          this.entries.set(readStorage(this.owner()));
        }
      });
    }
  }

  add(product: Product, quantity = 1): void {
    const amount = clampQuantity(quantity);
    if (!amount) {
      return;
    }
    this.added.set(product.ref, product);
    this.apply((lines) => addLine(lines, product.ref, amount));
    this.send((cartId) => this.api.add(cartId, product.ref, amount));
  }

  setQuantity(productId: string, quantity: number): void {
    const ref = this.refOf(productId);
    if (!ref || !Number.isFinite(quantity)) {
      return;
    }
    if (quantity <= 0) {
      this.remove(productId);
      return;
    }
    const amount = clampQuantity(quantity);
    this.apply((lines) => setLine(lines, ref, amount));
    this.send((cartId) => this.api.setQuantity(cartId, ref, amount));
  }

  remove(productId: string): void {
    const ref = this.refOf(productId);
    if (!ref) {
      return;
    }
    this.apply((lines) => lines.filter((line) => line.ref !== ref));
    this.send((cartId) => this.api.setQuantity(cartId, ref, 0));
  }

  clear(): void {
    this.apply(() => []);
    this.send((cartId) => this.api.clear(cartId));
  }

  contains(productId: string): boolean {
    return this.lines().some((line) => line.product.id === productId);
  }

  private refOf(productId: string): string | undefined {
    return this.lines().find((line) => line.product.id === productId)?.product.ref;
  }

  private apply(change: Change): void {
    this.entries.update(change);
    this.replay?.push(change);
  }

  /** Connecté, le serveur reconnaît le compte au jeton ; sinon, à l'identifiant du navigateur. */
  private cartIdForCalls(): string | null {
    return this.auth.isAuthenticated() ? null : (readCartId() ?? createCartId());
  }

  /** Envoie une modification, ou le panier entier si un échange précédent a échoué. */
  private send(call: (cartId: string | null) => Observable<unknown>): void {
    this.outbox.next(() => {
      const cartId = this.cartIdForCalls();
      const request = this.needsResync ? this.api.replace(cartId, this.entries()) : call(cartId);
      return request.pipe(
        tap(() => {
          this.needsResync = false;
          this.sync.set('synced');
        }),
        catchError(() => {
          this.needsResync = true;
          this.sync.set('offline');
          return EMPTY;
        }),
      );
    });
  }

  private onIdentity(userId: string | null): void {
    const previous = this.identity;
    this.identity = userId;
    if (previous === userId) {
      return;
    }
    if (previous) {
      // Fin de session (ou changement de compte) : le panier reste enregistré
      // sur le compte, pas sur l'appareil. Sur un poste partagé, le suivant ne
      // le voit pas, et un autre compte n'en hérite pas.
      this.entries.set([]);
      this.added.clear();
      removeCartId();
      this.needsResync = false;
      this.sync.set('local');
    }
    this.owner.set(ownerOf(userId));
    if (userId !== null || previous === undefined) {
      this.reload();
    }
  }

  /**
   * Reprend le panier du serveur. À la connexion, le panier invité y est
   * fusionné. Un panier tenu jusqu'ici par le seul navigateur (serveur vide
   * ou injoignable la dernière fois) est envoyé au serveur plutôt que perdu.
   */
  private reload(): void {
    this.replay = [];
    this.outbox.next(() => {
      const loggedIn = this.auth.isAuthenticated();
      const guestId = readCartId();
      const local = this.entries();

      let request: Observable<ServerCart>;
      if (loggedIn && guestId) {
        request = this.api.merge(guestId).pipe(tap(() => removeCartId()));
      } else if (loggedIn || guestId) {
        request = this.api.get(loggedIn ? null : guestId);
      } else if (local.length) {
        request = this.api.replace(this.cartIdForCalls(), local);
      } else {
        this.replay = null;
        return EMPTY;
      }

      return request.pipe(
        switchMap((server) =>
          !server.lines.length && local.length && !(loggedIn && guestId)
            ? this.api.replace(this.cartIdForCalls(), local)
            : [server],
        ),
        tap((server) => {
          const pending = this.replay ?? [];
          this.replay = null;
          this.entries.set(pending.reduce((lines, change) => change(lines), server.lines));
          this.needsResync = false;
          this.sync.set('synced');
        }),
        catchError(() => {
          this.replay = null;
          this.sync.set('offline');
          return EMPTY;
        }),
      );
    });
  }
}

const round = (value: number): number => Math.round(value * 100) / 100;

const clampQuantity = (quantity: number): number =>
  Number.isFinite(quantity) ? Math.min(MAX_QUANTITY, Math.max(0, Math.round(quantity))) : 0;

const addLine = (lines: ServerCartLine[], ref: string, quantity: number): ServerCartLine[] =>
  lines.some((line) => line.ref === ref)
    ? lines.map((line) =>
        line.ref === ref
          ? { ref, quantity: Math.min(MAX_QUANTITY, line.quantity + quantity) }
          : line,
      )
    : [...lines, { ref, quantity }];

const setLine = (lines: ServerCartLine[], ref: string, quantity: number): ServerCartLine[] =>
  lines.some((line) => line.ref === ref)
    ? lines.map((line) => (line.ref === ref ? { ref, quantity } : line))
    : [...lines, { ref, quantity }];

/** Applique le palier dégressif correspondant à la quantité commandée. */
const repriceLine = (line: CartLine): CartLine => {
  const tier = [...line.product.priceTiers]
    .sort((a, b) => a.minQty - b.minQty)
    .filter((candidate) => line.quantity >= candidate.minQty)
    .pop();
  return { ...line, unitPrice: tier?.unitPrice ?? line.product.price };
};

const ownerOf = (userId: string | null): string => (userId ? `user:${userId}` : 'guest');

interface StoredCart {
  owner: string;
  lines: ServerCartLine[];
}

/** Contenu local, s'il appartient bien au propriétaire courant. */
const readStorage = (owner: string): ServerCartLine[] => {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    const parsed = raw ? (JSON.parse(raw) as StoredCart | ServerCartLine[]) : null;
    // Avant cart-service, la copie locale était un simple tableau, tenu sans compte.
    const stored: StoredCart | null = Array.isArray(parsed)
      ? { owner: 'guest', lines: parsed }
      : parsed;
    if (!stored || stored.owner !== owner || !Array.isArray(stored.lines)) {
      return [];
    }
    return stored.lines.filter((line) => typeof line?.ref === 'string' && line.quantity > 0);
  } catch {
    return [];
  }
};

const writeStorage = (owner: string, lines: ServerCartLine[]): void => {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({ owner, lines } satisfies StoredCart));
  } catch {
    // Navigation privée ou stockage bloqué : le panier reste en mémoire et sur le serveur.
  }
};

/** Repli quand le stockage est bloqué : l'identifiant vaut alors pour cette visite. */
let memoryCartId: string | null = null;

const readCartId = (): string | null => {
  try {
    return localStorage.getItem(CART_ID_KEY);
  } catch {
    return memoryCartId;
  }
};

/** UUID aléatoire : impossible à deviner, il tient lieu de clé du panier invité. */
const createCartId = (): string => {
  const id = crypto.randomUUID();
  try {
    localStorage.setItem(CART_ID_KEY, id);
  } catch {
    memoryCartId = id;
  }
  return id;
};

const removeCartId = (): void => {
  memoryCartId = null;
  try {
    localStorage.removeItem(CART_ID_KEY);
  } catch {
    // Rien à faire.
  }
};
