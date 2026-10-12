import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, forkJoin, map, of } from 'rxjs';

import { CatalogSort, EMPTY_FILTERS, Product } from '../models/catalog';
import { CatalogService } from '../services/catalog-service';
import { ApiCard, ApiPage, HttpCatalogApi } from './catalog-api';

/** Ligne de la liste de suggestions : de quoi s'afficher et ouvrir la fiche. */
export interface SearchSuggestion {
  slug: string;
  name: string;
  shortName: string;
  ref: string;
  cas?: string;
  image: string;
  imageAlt: string;
}

/** État d'une recherche, tel qu'il figure dans l'URL de /recherche. */
export interface SearchQuery {
  q: string;
  sort: CatalogSort;
  stockOnly: boolean;
  /** À partir de 1, comme dans l'URL. */
  page: number;
  size: number;
}

export interface SearchFacet {
  id: string;
  name: string;
  count: number;
}

export interface SearchPage {
  items: Product[];
  total: number;
  totalPages: number;
  /** Répartition des résultats par division. */
  categories: SearchFacet[];
}

/**
 * Frontière avec la recherche du catalogue. Les suggestions et la page de
 * résultats en dépendent ; brancher le serveur ou revenir au filtrage local
 * se fait dans `app.config.ts`, sans toucher aux écrans.
 */
export abstract class SearchApi {
  abstract suggest(q: string, limit: number): Observable<SearchSuggestion[]>;
  abstract search(query: SearchQuery): Observable<SearchPage>;
}

interface ApiSuggestion {
  slug: string;
  name: string;
  shortName: string | null;
  ref: string;
  cas: string | null;
  image: string | null;
  imageAlt: string;
}

interface ApiFacets {
  categories: { value: string; label: string; count: number }[];
}

/**
 * Recherche servie par catalog-service : classement, filtre de stock, tri par
 * prix et pagination sont faits en SQL, le navigateur ne reçoit qu'une page.
 */
@Injectable()
export class HttpSearchApi extends SearchApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/catalog';

  suggest(q: string, limit: number): Observable<SearchSuggestion[]> {
    return this.http
      .get<ApiSuggestion[]>(`${this.base}/suggest`, { params: { q, limit } })
      .pipe(
        map((rows) =>
          rows.map((row) => ({
            slug: row.slug,
            name: row.name,
            shortName: row.shortName || row.name,
            ref: row.ref,
            cas: row.cas || undefined,
            image: HttpCatalogApi.image(row.image),
            imageAlt: row.imageAlt,
          })),
        ),
      );
  }

  search(query: SearchQuery): Observable<SearchPage> {
    const common = { q: query.q, stock: query.stockOnly };
    return forkJoin({
      page: this.http.get<ApiPage<ApiCard>>(`${this.base}/products`, {
        params: { ...common, sort: query.sort, page: query.page - 1, size: query.size },
      }),
      facets: this.http.get<ApiFacets>(`${this.base}/facets`, { params: common }),
    }).pipe(
      map(({ page, facets }) => ({
        items: page.items.map((card) => HttpCatalogApi.toProduct(card)),
        total: page.total,
        totalPages: page.totalPages,
        categories: facets.categories.map((facet) => ({
          id: facet.value,
          name: facet.label,
          count: facet.count,
        })),
      })),
    );
  }
}

/**
 * Recherche en mémoire sur le catalogue déjà chargé : même contrat, utile pour
 * les données de démonstration et les tests.
 */
@Injectable()
export class LocalSearchApi extends SearchApi {
  private readonly catalog = inject(CatalogService);

  suggest(q: string, limit: number): Observable<SearchSuggestion[]> {
    return of(
      this.catalog.suggest(q, limit).map((product) => ({
        slug: product.slug,
        name: product.name,
        shortName: product.shortName,
        ref: product.ref,
        cas: product.cas,
        image: product.image,
        imageAlt: product.imageAlt,
      })),
    );
  }

  search(query: SearchQuery): Observable<SearchPage> {
    const all = this.catalog.search(
      { ...EMPTY_FILTERS, query: query.q, stockOnly: query.stockOnly },
      query.sort,
    );
    const counts = new Map<string, number>();
    for (const product of all) {
      counts.set(product.categoryId, (counts.get(product.categoryId) ?? 0) + 1);
    }
    const start = (query.page - 1) * query.size;
    return of({
      items: all.slice(start, start + query.size),
      total: all.length,
      totalPages: Math.ceil(all.length / query.size),
      categories: [...counts.entries()]
        .map(([id, count]) => ({ id, name: this.catalog.categoryById(id)?.name ?? id, count }))
        .sort((a, b) => b.count - a.count),
    });
  }
}
