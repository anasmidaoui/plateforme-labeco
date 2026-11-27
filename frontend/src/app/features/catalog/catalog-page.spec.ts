import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { AuthApi } from '../../../core/api/auth-api';
import { MockAuthApi } from '../../../core/api/auth-api.mock';
import { CartApi, MockCartApi } from '../../../core/api/cart-api';
import { CatalogApi, MockCatalogApi } from '../../../core/api/catalog-api';
import { CommerceApi, MockCommerceApi } from '../../../core/api/commerce-api';
import { CatalogFilters } from '../../../core/models/catalog';
import { CatalogPage } from './catalog-page';

/** Filtres appliqués par la page (membre protégé, lu ici pour le test). */
const filtersOf = (page: CatalogPage) =>
  (page as unknown as { filters: () => CatalogFilters }).filters();

describe('CatalogPage', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'catalogue', component: CatalogPage }]),
        { provide: CatalogApi, useClass: MockCatalogApi },
        { provide: CommerceApi, useClass: MockCommerceApi },
        { provide: AuthApi, useClass: MockAuthApi },
        { provide: CartApi, useClass: MockCartApi },
      ],
    });
  });

  it('applique la division de l’URL à l’ouverture', async () => {
    const harness = await RouterTestingHarness.create();
    const page = await harness.navigateByUrl('/catalogue?categorie=verrerie', CatalogPage);

    expect(filtersOf(page).categoryIds).toEqual(['verrerie']);
  });

  it('suit un changement de division sans recréer la page', async () => {
    const harness = await RouterTestingHarness.create();
    const first = await harness.navigateByUrl('/catalogue?categorie=verrerie', CatalogPage);
    const second = await harness.navigateByUrl('/catalogue?categorie=chimie&q=acide', CatalogPage);

    // Même instance : seul le query param change, Angular réutilise le
    // composant. C'est ce cas qui laissait l'ancienne division affichée.
    expect(second).toBe(first);
    expect(filtersOf(second).categoryIds).toEqual(['chimie']);
    expect(filtersOf(second).query).toBe('acide');
  });
});
