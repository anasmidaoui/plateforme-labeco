import { TestBed } from '@angular/core/testing';
import { Route, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { routes } from '../../app.routes';
import { AssistantApi, OfflineAssistantApi } from '../../../core/api/assistant-api';
import { AuthApi } from '../../../core/api/auth-api';
import { MockAuthApi } from '../../../core/api/auth-api.mock';
import { CartApi, MockCartApi } from '../../../core/api/cart-api';
import { CatalogApi, MockCatalogApi } from '../../../core/api/catalog-api';
import { CommerceApi, MockCommerceApi } from '../../../core/api/commerce-api';
import { LocalSearchApi, SearchApi } from '../../../core/api/search-api';
import { INFO_PAGES } from '../../../core/data/info-pages';
import { SiteFooter } from '../../layout/site-footer';

/** Chemins de la boutique (enfants de la coquille ShopLayout). */
const shopRoutes = (): Route[] => routes.find((route) => route.path === '')?.children ?? [];

describe('Pages d’information', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes),
        { provide: CatalogApi, useClass: MockCatalogApi },
        { provide: AuthApi, useClass: MockAuthApi },
        // La page s'affiche dans la coquille de la boutique : en-tête, panier, assistant.
        { provide: CartApi, useClass: MockCartApi },
        { provide: CommerceApi, useClass: MockCommerceApi },
        { provide: SearchApi, useClass: LocalSearchApi },
        { provide: AssistantApi, useClass: OfflineAssistantApi },
      ],
    });
  });

  it('chaque route d’information a un contenu, et chaque contenu une route', () => {
    const infoRoutes = shopRoutes().filter((route) => route.data?.['page']);
    for (const route of infoRoutes) {
      expect(INFO_PAGES[route.data!['page']], route.path).toBeDefined();
      expect(route.path).toBe(route.data!['page']);
    }
    expect(infoRoutes.map((route) => route.path).sort()).toEqual(Object.keys(INFO_PAGES).sort());
  });

  it('aucun lien du pied de page ne renvoie à l’accueil ni vers une page inexistante', () => {
    const fixture = TestBed.createComponent(SiteFooter);
    fixture.detectChanges();

    const known = new Set(shopRoutes().map((route) => `/${route.path}`));
    const links = [...(fixture.nativeElement as HTMLElement).querySelectorAll('a[href]')].map((link) =>
      (link.getAttribute('href') ?? '').split(/[?#]/)[0],
    );

    expect(links.length).toBeGreaterThan(10);
    for (const href of links) {
      expect(href, 'lien du pied de page vers l’accueil').not.toBe('/');
      expect(known.has(href), `route inconnue : ${href}`).toBe(true);
    }
  });

  it('affiche la page demandée par la route', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/cgv');

    // La page s'affiche dans la coquille de la boutique.
    const page = harness.routeNativeElement?.querySelector('app-info-page');
    expect(page?.querySelector('h1')?.textContent).toContain('Conditions générales de vente B2B');
    expect(page?.textContent).toContain('3 000 DH HT');
  });
});
