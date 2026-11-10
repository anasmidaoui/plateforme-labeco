import { Injectable, WritableSignal, computed, inject, signal } from '@angular/core';
import { Observable, retry, timer } from 'rxjs';

import { CatalogApi } from '../api/catalog-api';
import { matchesQuery, relevanceScore } from '../../shared/utils/product-match';
import {
  CatalogFilters,
  CatalogSort,
  Category,
  Product,
  QuickAccessItem,
  isAvailableNow,
} from '../models/catalog';
import { FEATURED_REFS } from '../data/products';

/** Attente avant la tentative n : 1 s, 2 s, 4 s… plafonnée à 30 s. */
export function retryDelay(attempt: number): number {
  return Math.min(1000 * 2 ** (attempt - 1), 30_000);
}

@Injectable({ providedIn: 'root' })
export class CatalogService {
  private readonly api = inject(CatalogApi);

  private readonly productsSignal = signal<Product[]>([]);
  private readonly categoriesSignal = signal<Category[]>([]);
  private readonly quickAccessSignal = signal<QuickAccessItem[]>([]);

  /** Slugs dont la fiche complète a déjà été demandée. */
  private readonly detailLoaded = new Set<string>();

  /** Chargements en échec, en attente de leur prochaine tentative. */
  private readonly failing = signal<ReadonlySet<string>>(new Set());

  readonly products = this.productsSignal.asReadonly();
  readonly categories = this.categoriesSignal.asReadonly();
  readonly quickAccess = this.quickAccessSignal.asReadonly();

  /** Au moins un avis publié : sans lui, le tri « Mieux notés » ne trierait rien. */
  readonly hasReviews = computed(() => this.productsSignal().some((product) => product.reviewCount > 0));

  /** Vrai tant que l'API ne répond pas ; les tentatives continuent en fond. */
  readonly unavailable = computed(() => this.failing().size > 0);

  /** Marques disponibles, pour la facette « Fabricant » du catalogue. */
  readonly brands = computed(() =>
    [...new Set(this.productsSignal().map((product) => product.brand))].sort((a, b) =>
      a.localeCompare(b, 'fr'),
    ),
  );

  /**
   * Sélection mise en avant sur l'accueil.
   *
   * FEATURED_REFS épingle des références choisies éditorialement. Avec le
   * catalogue réel elles n'existent pas — la section restait vide. On retombe
   * donc sur une sélection calculée : disponible, tarifé et illustré, c'est-à-
   * dire les seuls produits réellement présentables en vitrine.
   */
  readonly featured = computed(() => {
    const products = this.productsSignal();
    const pinned = FEATURED_REFS.map((ref) =>
      products.find((product) => product.ref === ref),
    ).filter((product): product is Product => !!product);

    if (pinned.length > 0) {
      return pinned;
    }

    return products
      .filter(
        (product) =>
          product.stockStatus === 'in-stock' &&
          product.price > 0 &&
          !product.image.includes('placeholder'),
      )
      .sort((a, b) => b.rating - a.rating || a.name.localeCompare(b.name, 'fr'))
      .slice(0, 4);
  });

  readonly newArrivals = computed(() =>
    this.productsSignal().filter((product) => product.isNew || product.isPromo),
  );

  constructor() {
    this.load('produits', this.api.getProducts(), this.productsSignal);
    this.load('divisions', this.api.getCategories(), this.categoriesSignal);
    this.load('raccourcis', this.api.getQuickAccess(), this.quickAccessSignal);
  }

  /**
   * Le catalogue n'est chargé qu'une fois, au démarrage de l'application.
   * Sans nouvelle tentative, un seul échec (API qui redémarre, 502 de nginx)
   * laissait les écrans sur « Chargement… » jusqu'au rechargement manuel.
   */
  private load<T>(key: string, source: Observable<T>, target: WritableSignal<T>): void {
    source
      .pipe(
        retry({
          delay: (_error, attempt) => {
            this.setFailing(key, true);
            return timer(retryDelay(attempt));
          },
        }),
      )
      .subscribe((value) => {
        target.set(value);
        this.setFailing(key, false);
      });
  }

  private setFailing(key: string, failing: boolean): void {
    this.failing.update((keys) => {
      const next = new Set(keys);
      if (failing) {
        next.add(key);
      } else {
        next.delete(key);
      }
      return next;
    });
  }

  categoryById(id: string): Category | undefined {
    return this.categoriesSignal().find((category) => category.id === id);
  }

  categoryBySlug(slug: string): Category | undefined {
    return this.categoriesSignal().find((category) => category.slug === slug);
  }

  productBySlug(slug: string): Product | undefined {
    return this.productsSignal().find((product) => product.slug === slug);
  }

  /**
   * Complète un produit avec sa description et ses spécifications.
   *
   * La liste du catalogue ne transporte pas ces champs — ils pèseraient
   * lourd sur 3 870 produits. La fiche produit appelle donc cette méthode à
   * l'ouverture : le produit enrichi remplace celui du signal, et l'écran se
   * réaffiche tout seul. Un produit déjà complété n'est pas redemandé.
   */
  ensureDetail(slug: string): void {
    if (!slug || this.detailLoaded.has(slug)) {
      return;
    }
    const known = this.productBySlug(slug);
    if (known && known.description) {
      this.detailLoaded.add(slug);
      return;
    }
    this.detailLoaded.add(slug);
    this.api.getProduct(slug).subscribe({
      next: (detail) => {
        if (!detail) {
          return;
        }
        this.productsSignal.update((products) => {
          const index = products.findIndex((product) => product.slug === slug);
          if (index === -1) {
            return [...products, detail];
          }
          const next = [...products];
          next[index] = { ...next[index], ...detail };
          return next;
        });
      },
      // Sur échec, on NE retire PAS le slug du cache : l'effect de la fiche
      // produit se réexécuterait et relancerait la requête en boucle. Un
      // produit sans description reste affichable avec son prix et son stock.
      error: () => undefined,
    });
  }

  /**
   * Reporte une modification faite dans la console sur la liste déjà chargée,
   * sans recharger les 3 870 familles : la boutique la voit aussitôt.
   */
  patchBySlug(slug: string, changes: Partial<Product>): void {
    this.productsSignal.update((products) =>
      products.map((product) => (product.slug === slug ? { ...product, ...changes } : product)),
    );
  }

  /** Référence archivée : elle quitte la liste, comme elle a quitté le catalogue public. */
  removeBySlug(slug: string): void {
    this.productsSignal.update((products) => products.filter((product) => product.slug !== slug));
    this.detailLoaded.delete(slug);
  }

  /** Redemande la fiche publique (création, restauration) : elle rejoint la liste. */
  refresh(slug: string): void {
    this.detailLoaded.delete(slug);
    this.ensureDetail(slug);
  }

  /**
   * Redemande la fiche de ces références : leur stock vient de bouger
   * (commande passée, expédiée ou annulée). La pastille et la quantité
   * disponible suivent sans recharger la page.
   */
  refreshStock(refs: readonly string[]): void {
    for (const ref of new Set(refs)) {
      const slug = this.productByRef(ref)?.slug;
      if (!slug) {
        continue;
      }
      this.api.getProduct(slug).subscribe({
        next: (detail) => {
          if (detail) {
            this.productsSignal.update((products) =>
              products.map((product) => (product.slug === slug ? { ...product, ...detail } : product)),
            );
          }
        },
        // Échec sans conséquence : la pastille sera à jour au prochain chargement.
        error: () => undefined,
      });
    }
  }

  productByRef(ref: string): Product | undefined {
    return this.productsSignal().find((product) => product.ref === ref);
  }

  /** Produits de la même catégorie, hors produit courant. */
  relatedTo(product: Product, limit = 4): Product[] {
    return this.productsSignal()
      .filter((candidate) => candidate.categoryId === product.categoryId && candidate.id !== product.id)
      .slice(0, limit);
  }

  /** Suggestions de la barre de recherche (référence, nom, CAS, molécule). */
  suggest(query: string, limit = 6): Product[] {
    if (query.trim().length < 2) {
      return [];
    }
    return this.productsSignal()
      .filter((product) => matchesQuery(product, query))
      .sort((a, b) => relevanceScore(b, query) - relevanceScore(a, query))
      .slice(0, limit);
  }

  /** Applique les filtres du catalogue puis le tri demandé. */
  search(filters: CatalogFilters, sort: CatalogSort = 'pertinence'): Product[] {
    const results = this.productsSignal().filter((product) => {
      if (!matchesQuery(product, filters.query)) {
        return false;
      }
      if (filters.categoryIds.length && !filters.categoryIds.includes(product.categoryId)) {
        return false;
      }
      if (filters.brands.length && !filters.brands.includes(product.brand)) {
        return false;
      }
      if (filters.stockOnly && !isAvailableNow(product.stockStatus)) {
        return false;
      }
      if (filters.hazards.length && !filters.hazards.some((hazard) => product.hazards.includes(hazard))) {
        return false;
      }
      if (filters.minPrice !== null && product.price < filters.minPrice) {
        return false;
      }
      if (filters.maxPrice !== null && product.price > filters.maxPrice) {
        return false;
      }
      return true;
    });

    return this.sort(results, sort, filters.query);
  }

  private sort(products: Product[], sort: CatalogSort, query = ''): Product[] {
    const sorted = [...products];
    switch (sort) {
      case 'prix-croissant':
        return sorted.sort((a, b) => a.price - b.price);
      case 'prix-decroissant':
        return sorted.sort((a, b) => b.price - a.price);
      case 'nouveautes':
        return sorted.sort((a, b) => Number(b.isNew ?? false) - Number(a.isNew ?? false));
      case 'notes':
        return sorted.sort((a, b) => b.rating - a.rating || b.reviewCount - a.reviewCount);
      default:
        // Pertinence : le disponible immédiatement d'abord, puis les mieux notés.
        return sorted.sort(
          (a, b) =>
            relevanceScore(b, query) - relevanceScore(a, query) ||
            Number(!isAvailableNow(a.stockStatus)) - Number(!isAvailableNow(b.stockStatus)) ||
            b.rating - a.rating,
        );
    }
  }
}
