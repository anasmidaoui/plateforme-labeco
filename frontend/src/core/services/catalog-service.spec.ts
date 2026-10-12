import { TestBed } from '@angular/core/testing';
import { Observable, defer, throwError } from 'rxjs';

import { CatalogApi, MockCatalogApi } from '../api/catalog-api';
import { Category, EMPTY_FILTERS, isAvailableNow } from '../models/catalog';
import { CatalogService, retryDelay } from './catalog-service';

describe('CatalogService', () => {
  let catalog: CatalogService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [{ provide: CatalogApi, useClass: MockCatalogApi }],
    });
    catalog = TestBed.inject(CatalogService);
  });

  it('charge le catalogue et les divisions au démarrage', () => {
    expect(catalog.products().length).toBeGreaterThan(0);
    expect(catalog.categories().length).toBe(8);
  });

  it('trouve un produit malgré les accents et la casse', () => {
    const results = catalog.search({ ...EMPTY_FILTERS, query: 'ACETONITRILE' });
    expect(results.some((product) => product.ref === 'CHEM-ACN-025')).toBe(true);
  });

  it('recherche par numéro CAS', () => {
    const results = catalog.search({ ...EMPTY_FILTERS, query: '75-05-8' });
    expect(results.length).toBeGreaterThan(0);
    expect(results[0].cas).toBe('75-05-8');
  });

  it('restreint les résultats à la division demandée', () => {
    const results = catalog.search({ ...EMPTY_FILTERS, categoryIds: ['verrerie'] });
    expect(results.length).toBeGreaterThan(0);
    expect(results.every((product) => product.categoryId === 'verrerie')).toBe(true);
  });

  it('combine les filtres marque et disponibilité', () => {
    const brand = catalog.brands()[0];
    const results = catalog.search({ ...EMPTY_FILTERS, brands: [brand], stockOnly: true });
    expect(results.every((product) => product.brand === brand)).toBe(true);
    expect(results.every((product) => isAvailableNow(product.stockStatus))).toBe(true);
  });

  it('applique les bornes de prix', () => {
    const results = catalog.search({ ...EMPTY_FILTERS, minPrice: 500, maxPrice: 3000 });
    expect(results.length).toBeGreaterThan(0);
    expect(results.every((product) => product.price >= 500 && product.price <= 3000)).toBe(true);
  });

  it('filtre sur les classes de danger', () => {
    const results = catalog.search({ ...EMPTY_FILTERS, hazards: ['corrosif'] });
    expect(results.length).toBeGreaterThan(0);
    expect(results.every((product) => product.hazards.includes('corrosif'))).toBe(true);
  });

  it('trie par prix croissant puis décroissant', () => {
    const asc = catalog.search(EMPTY_FILTERS, 'prix-croissant').map((product) => product.price);
    const desc = catalog.search(EMPTY_FILTERS, 'prix-decroissant').map((product) => product.price);

    expect([...asc].sort((a, b) => a - b)).toEqual(asc);
    expect([...desc].sort((a, b) => b - a)).toEqual(desc);
  });

  it('ne suggère rien en dessous de deux caractères', () => {
    expect(catalog.suggest('a')).toEqual([]);
    expect(catalog.suggest('pip').length).toBeGreaterThan(0);
  });

  it('propose des produits de la même division, sans le produit courant', () => {
    const product = catalog.productByRef('NL-CENT-4R-2025')!;
    const related = catalog.relatedTo(product);

    expect(related.length).toBeGreaterThan(0);
    expect(related.every((candidate) => candidate.categoryId === product.categoryId)).toBe(true);
    expect(related.some((candidate) => candidate.id === product.id)).toBe(false);
  });

  it('expose une sélection mise en avant résolue depuis les références', () => {
    expect(catalog.featured().length).toBe(4);
    expect(catalog.featured().every((product) => !!product.ref)).toBe(true);
  });
});

describe('CatalogService — API indisponible au démarrage', () => {
  afterEach(() => vi.useRealTimers());

  it('retente le chargement puis remplit les divisions quand l’API revient', () => {
    vi.useFakeTimers();
    let attempts = 0;

    // Les deux premières requêtes échouent, comme un 502 pendant un redémarrage.
    class FlakyCatalogApi extends MockCatalogApi {
      override getCategories(): Observable<Category[]> {
        return defer(() =>
          ++attempts < 3 ? throwError(() => new Error('502 Bad Gateway')) : super.getCategories(),
        );
      }
    }

    TestBed.configureTestingModule({
      providers: [{ provide: CatalogApi, useClass: FlakyCatalogApi }],
    });
    const catalog = TestBed.inject(CatalogService);

    expect(catalog.categories()).toEqual([]);
    expect(catalog.unavailable()).toBe(true);

    vi.advanceTimersByTime(retryDelay(1));
    expect(attempts).toBe(2);
    expect(catalog.categories()).toEqual([]);

    vi.advanceTimersByTime(retryDelay(2));
    expect(attempts).toBe(3);
    expect(catalog.categories().length).toBe(8);
    expect(catalog.unavailable()).toBe(false);
  });

  it('espace les tentatives sans dépasser 30 s', () => {
    expect([1, 2, 3, 4].map(retryDelay)).toEqual([1000, 2000, 4000, 8000]);
    expect(retryDelay(20)).toBe(30_000);
  });
});
