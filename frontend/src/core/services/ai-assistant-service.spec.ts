import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';

import { AssistantAnswer, AssistantApi } from '../api/assistant-api';
import { CatalogApi, MockCatalogApi } from '../api/catalog-api';
import { PRODUCTS } from '../data/products';
import { AiAssistantService } from './ai-assistant-service';

class StubAssistantApi extends AssistantApi {
  calls = 0;
  reply: () => Observable<AssistantAnswer> = () => of({ text: '', productSlugs: [], action: null });

  ask(): Observable<AssistantAnswer> {
    this.calls++;
    return this.reply();
  }
}

describe('AiAssistantService', () => {
  let api: StubAssistantApi;
  let assistant: AiAssistantService;

  beforeEach(() => {
    api = new StubAssistantApi();
    TestBed.configureTestingModule({
      providers: [
        { provide: CatalogApi, useClass: MockCatalogApi },
        { provide: AssistantApi, useValue: api },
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
});
