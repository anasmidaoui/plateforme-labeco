import { HttpErrorResponse } from '@angular/common/http';
import { computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';

import { AssistantAnswer, AssistantApi } from '../api/assistant-api';
import { CatalogApi, MockCatalogApi } from '../api/catalog-api';
import { PRODUCTS } from '../data/products';
import { AiAssistantService } from './ai-assistant-service';
import { AuthService } from './auth-service';

class StubAssistantApi extends AssistantApi {
  calls = 0;
  reply: () => Observable<AssistantAnswer> = () => of({ text: '', productSlugs: [], action: null });

  ask(): Observable<AssistantAnswer> {
    this.calls++;
    return this.reply();
  }
}

/** Seuls l'identité du compte et l'état connecté comptent pour l'assistant. */
class FakeAuth {
  readonly user = signal<{ id: string } | null>({ id: 'u1' });
  readonly isAuthenticated = computed(() => this.user() !== null);
}

describe('AiAssistantService', () => {
  let api: StubAssistantApi;
  let auth: FakeAuth;
  let assistant: AiAssistantService;

  beforeEach(() => {
    api = new StubAssistantApi();
    auth = new FakeAuth();
    TestBed.configureTestingModule({
      providers: [
        { provide: CatalogApi, useClass: MockCatalogApi },
        { provide: AssistantApi, useValue: api },
        { provide: AuthService, useValue: auth },
      ],
    });
    assistant = TestBed.inject(AiAssistantService);
  });

  const last = () => assistant.messages().at(-1)!;

  it('affiche la réponse du serveur, ses vignettes et la recherche proposée', () => {
    const product = PRODUCTS[0];
    api.reply = () =>
      of({
        text: 'Voici une référence.',
        productSlugs: [product.slug, 'slug-inconnu'],
        action: { type: 'search', q: 'gants', stockOnly: true, total: 12 },
      });

    assistant.ask('gants nitrile');

    expect(last().text).toBe('Voici une référence.');
    expect(last().products.map((p) => p.slug)).toEqual([product.slug]);
    expect(last().action).toEqual({ type: 'search', q: 'gants', stockOnly: true, total: 12 });
  });

  it('retombe sur les réponses locales et cesse d’appeler un serveur non configuré', () => {
    api.reply = () =>
      throwError(
        () => new HttpErrorResponse({ status: 503, error: { code: 'ASSISTANT_DISABLED' } }),
      );

    assistant.ask('centrifugeuse');
    expect(last().author).toBe('assistant');
    expect(last().text).toContain('rotor');

    assistant.ask('gants');
    expect(api.calls).toBe(1);
  });

  it('openWith pose la saisie de la barre de recherche', () => {
    assistant.openWith('  acétonitrile  ');

    expect(assistant.isOpen()).toBe(true);
    expect(assistant.messages().some((m) => m.author === 'user' && m.text === 'acétonitrile')).toBe(true);
  });

  it('un visiteur ne peut rien envoyer : le panneau s’ouvre sur l’invitation à se connecter', () => {
    auth.user.set(null);

    assistant.ask('acétonitrile');
    assistant.openWith('gants nitrile');

    expect(assistant.canAsk()).toBe(false);
    expect(assistant.isOpen()).toBe(true);
    expect(api.calls).toBe(0);
    expect(assistant.messages()).toHaveLength(1);
  });

  it('une nouvelle discussion efface l’échange et ignore la réponse encore attendue', () => {
    const late = new Subject<AssistantAnswer>();
    api.reply = () => late;
    assistant.ask('acétonitrile');
    expect(assistant.pending()).toBe(true);

    assistant.reset();
    late.next({ text: 'Réponse tardive', productSlugs: [], action: null });

    expect(assistant.pending()).toBe(false);
    expect(assistant.hasConversation()).toBe(false);
    expect(assistant.messages()).toHaveLength(1);
    expect(assistant.messages()[0].author).toBe('assistant');
  });

  it('une nouvelle discussion retente le serveur après un « non configuré »', () => {
    api.reply = () =>
      throwError(
        () => new HttpErrorResponse({ status: 503, error: { code: 'ASSISTANT_DISABLED' } }),
      );
    assistant.ask('centrifugeuse');
    assistant.reset();

    api.reply = () => of({ text: 'Réponse du serveur', productSlugs: [], action: null });
    assistant.ask('gants');

    expect(api.calls).toBe(2);
    expect(last().text).toBe('Réponse du serveur');
  });

  it('la conversation d’un compte disparaît à la déconnexion', () => {
    assistant.ask('acétonitrile');
    expect(assistant.hasConversation()).toBe(true);

    auth.user.set(null);
    TestBed.tick();

    expect(assistant.hasConversation()).toBe(false);
  });

  it('la vérification périodique du même compte ne vide pas la conversation', () => {
    assistant.ask('acétonitrile');

    auth.user.set({ id: 'u1' });
    TestBed.tick();

    expect(assistant.hasConversation()).toBe(true);
  });
});
