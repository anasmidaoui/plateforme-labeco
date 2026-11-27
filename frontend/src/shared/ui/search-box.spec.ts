import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';

import { AssistantApi, OfflineAssistantApi } from '../../core/api/assistant-api';
import { AuthApi } from '../../core/api/auth-api';
import { MockAuthApi } from '../../core/api/auth-api.mock';
import { CatalogApi, MockCatalogApi } from '../../core/api/catalog-api';
import { SearchApi, SearchPage, SearchSuggestion } from '../../core/api/search-api';
import { SearchBox } from './search-box';

const SUGGESTIONS: SearchSuggestion[] = [
  { slug: 'gants-a', name: 'Gants A', shortName: 'Gants A', ref: 'G-A', image: '', imageAlt: '' },
  { slug: 'gants-b', name: 'Gants B', shortName: 'Gants B', ref: 'G-B', image: '', imageAlt: '' },
];

/** Compte les appels : le debounce doit en éviter un par frappe. */
class StubSearchApi extends SearchApi {
  calls: string[] = [];

  suggest(q: string): Observable<SearchSuggestion[]> {
    this.calls.push(q);
    return of(SUGGESTIONS);
  }

  search(): Observable<SearchPage> {
    return of({ items: [], total: 0, totalPages: 0, categories: [] });
  }
}

const wait = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

describe('SearchBox', () => {
  let api: StubSearchApi;
  let router: Router;

  beforeEach(() => {
    localStorage.clear();
    api = new StubSearchApi();
    TestBed.configureTestingModule({
      imports: [SearchBox],
      providers: [
        provideRouter([]),
        { provide: SearchApi, useValue: api },
        { provide: CatalogApi, useClass: MockCatalogApi },
        { provide: AssistantApi, useClass: OfflineAssistantApi },
        { provide: AuthApi, useClass: MockAuthApi },
      ],
    });
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
  });

  /** ngModel s'enregistre de façon asynchrone dans le formulaire : on l'attend. */
  async function render() {
    const fixture = TestBed.createComponent(SearchBox);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture;
  }

  async function typeInto(fixture: ReturnType<typeof TestBed.createComponent<SearchBox>>, text: string) {
    const input: HTMLInputElement = fixture.nativeElement.querySelector('input');
    for (let i = 1; i <= text.length; i++) {
      input.value = text.slice(0, i);
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    }
    await wait(260);
    await fixture.whenStable();
    fixture.detectChanges();
    return input;
  }

  it('n’interroge le serveur qu’une fois la frappe terminée', async () => {
    const fixture = await render();

    await typeInto(fixture, 'gants');

    expect(api.calls).toEqual(['gants']);
    const options = fixture.nativeElement.querySelectorAll('[role="option"]');
    // 2 produits + « Voir tous les résultats »
    expect(options.length).toBe(3);
  });

  it('se parcourt au clavier et ouvre la suggestion choisie', async () => {
    const fixture = await render();
    const input = await typeInto(fixture, 'gants');

    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown' }));
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown' }));
    fixture.detectChanges();
    expect(input.getAttribute('aria-activedescendant')).toMatch(/-1$/);

    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(router.navigate).toHaveBeenCalledWith(['/produit', 'gants-b']);
  });

  it('mémorise la recherche lancée et la repropose champ vide', async () => {
    const fixture = await render();
    await typeInto(fixture, 'gants');

    fixture.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
    expect(router.navigate).toHaveBeenCalledWith(['/recherche'], { queryParams: { q: 'gants' } });

    const input: HTMLInputElement = fixture.nativeElement.querySelector('input');
    input.value = '';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('focus'));
    fixture.detectChanges();
    const options = fixture.nativeElement.querySelectorAll('[role="option"]');
    expect(options.length).toBe(1);
    expect(options[0].textContent).toContain('gants');
  });
});
