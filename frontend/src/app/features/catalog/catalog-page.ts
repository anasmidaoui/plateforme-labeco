import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { toSignal } from '@angular/core/rxjs-interop';

import { CatalogFilters, CatalogSort, EMPTY_FILTERS, HazardClass } from '../../../core/models/catalog';
import { CatalogService } from '../../../core/services/catalog-service';
import { PageItem, paginationWindow } from '../../../shared/utils/pagination';
import { DirhamPipe } from '../../../shared/pipes/dirham-pipe';
import { ProductCard } from '../../../shared/ui/product-card';

const PAGE_SIZE = 9;

interface ActiveChip {
  label: string;
  clear: () => void;
}

@Component({
  selector: 'app-catalog-page',
  imports: [FormsModule, RouterLink, ProductCard, DirhamPipe],
  templateUrl: './catalog-page.html',
})
export class CatalogPage {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  protected readonly catalog = inject(CatalogService);

  private readonly params = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  protected readonly filters = signal<CatalogFilters>({ ...EMPTY_FILTERS });
  protected readonly sort = signal<CatalogSort>('pertinence');
  protected readonly view = signal<'grid' | 'list'>('grid');
  protected readonly page = signal(1);
  protected readonly filtersOpen = signal(false);
  protected readonly brandQuery = signal('');

  /** Catégorie ouverte via l'URL (`?categorie=chimie`), pour le fil d'Ariane. */
  protected readonly currentCategory = computed(() => {
    const id = this.params().get('categorie');
    return id ? this.catalog.categoryById(id) : undefined;
  });

  protected readonly results = computed(() => this.catalog.search(this.filters(), this.sort()));

  protected readonly pageCount = computed(() =>
    Math.max(1, Math.ceil(this.results().length / PAGE_SIZE)),
  );

  protected readonly pagedResults = computed(() => {
    const start = (this.page() - 1) * PAGE_SIZE;
    return this.results().slice(start, start + PAGE_SIZE);
  });

  /** Numéros de page affichés, tronqués — voir shared/utils/pagination.ts. */
  protected readonly pages = computed<PageItem[]>(() =>
    paginationWindow(this.pageCount(), this.page()),
  );

  /** Facettes « catégories » avec le nombre de références réellement présentes. */
  protected readonly categoryFacets = computed(() =>
    this.catalog.categories().map((category) => ({
      ...category,
      count: this.catalog.products().filter((product) => product.categoryId === category.id).length,
    })),
  );

  protected readonly brandFacets = computed(() => {
    const needle = this.brandQuery().toLowerCase();
    return this.catalog
      .brands()
      .filter((brand) => brand.toLowerCase().includes(needle))
      .map((brand) => ({
        brand,
        count: this.catalog.products().filter((product) => product.brand === brand).length,
      }));
  });

  protected readonly availabilityFacets = computed(() => {
    const products = this.catalog.products();
    return {
      inStock: products.filter((product) => product.stockStatus === 'in-stock').length,
      onOrder: products.filter((product) => product.stockStatus === 'on-order').length,
      low: products.filter((product) => product.stockStatus === 'low-stock').length,
    };
  });

  protected readonly priceBounds = computed(() => {
    const prices = this.catalog.products().map((product) => product.price);
    return prices.length
      ? { min: Math.min(...prices), max: Math.max(...prices) }
      : { min: 0, max: 0 };
  });

  protected readonly activeChips = computed<ActiveChip[]>(() => {
    const filters = this.filters();
    const chips: ActiveChip[] = [];
    if (filters.query) {
      chips.push({ label: `« ${filters.query} »`, clear: () => this.patch({ query: '' }) });
    }
    for (const id of filters.categoryIds) {
      const category = this.catalog.categoryById(id);
      chips.push({
        label: category?.name ?? id,
        clear: () => this.toggleCategory(id),
      });
    }
    for (const brand of filters.brands) {
      chips.push({ label: `Marque : ${brand}`, clear: () => this.toggleBrand(brand) });
    }
    for (const hazard of filters.hazards) {
      chips.push({ label: `Danger : ${hazard}`, clear: () => this.toggleHazard(hazard) });
    }
    if (filters.stockOnly) {
      chips.push({ label: 'En stock immédiat', clear: () => this.patch({ stockOnly: false }) });
    }
    if (filters.minPrice !== null || filters.maxPrice !== null) {
      chips.push({
        label: `Prix : ${filters.minPrice ?? 0} – ${filters.maxPrice ?? '∞'} DH`,
        clear: () => this.patch({ minPrice: null, maxPrice: null }),
      });
    }
    return chips;
  });

  constructor() {
    // Les paramètres d'URL pilotent les filtres : liens entrants, partage, retour arrière.
    // Un effect et non une lecture unique : passer d'une division à l'autre ne
    // change que les query params, Angular garde alors le même composant, et
    // une lecture au constructeur laissait l'ancienne division affichée.
    effect(() => {
      const params = this.params();
      untracked(() => {
        this.applyParams(params.get('categorie'), params.get('q'));
        this.page.set(1);
      });
    });
  }

  protected patch(changes: Partial<CatalogFilters>): void {
    this.filters.update((filters) => ({ ...filters, ...changes }));
    this.page.set(1);
  }

  protected toggleCategory(id: string): void {
    this.filters.update((filters) => ({
      ...filters,
      categoryIds: filters.categoryIds.includes(id)
        ? filters.categoryIds.filter((candidate) => candidate !== id)
        : [...filters.categoryIds, id],
    }));
    this.page.set(1);
  }

  protected toggleBrand(brand: string): void {
    this.filters.update((filters) => ({
      ...filters,
      brands: filters.brands.includes(brand)
        ? filters.brands.filter((candidate) => candidate !== brand)
        : [...filters.brands, brand],
    }));
    this.page.set(1);
  }

  protected toggleHazard(hazard: HazardClass): void {
    this.filters.update((filters) => ({
      ...filters,
      hazards: filters.hazards.includes(hazard)
        ? filters.hazards.filter((candidate) => candidate !== hazard)
        : [...filters.hazards, hazard],
    }));
    this.page.set(1);
  }

  protected resetFilters(): void {
    this.filters.set({ ...EMPTY_FILTERS });
    this.page.set(1);
    this.router.navigate([], { relativeTo: this.route, queryParams: {} });
  }

  protected goToPage(page: number): void {
    this.page.set(Math.min(Math.max(1, page), this.pageCount()));
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  private applyParams(categorie: string | null, query: string | null): void {
    this.filters.set({
      ...EMPTY_FILTERS,
      categoryIds: categorie ? [categorie] : [],
      query: query ?? '',
    });
  }
}
