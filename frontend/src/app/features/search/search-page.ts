import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Params, Router, RouterLink } from '@angular/router';
import { catchError, map, of, scan, startWith, switchMap } from 'rxjs';

import { SearchApi, SearchPage as ResultPage, SearchQuery } from '../../../core/api/search-api';
import { CatalogSort } from '../../../core/models/catalog';
import { CatalogService } from '../../../core/services/catalog-service';
import { ProductCard } from '../../../shared/ui/product-card';
import { ELLIPSIS, paginationWindow } from '../../../shared/utils/pagination';

const PAGE_SIZE = 24;
const SORTS: CatalogSort[] = ['pertinence', 'prix-croissant', 'prix-decroissant', 'nouveautes', 'notes'];

/** Pendant un chargement, la page précédente reste affichée. */
type LoadState =
  | { status: 'loading'; page: ResultPage | null }
  | { status: 'error' }
  | { status: 'ready'; page: ResultPage };

/**
 * Résultats de recherche, servis page par page par le serveur.
 *
 * Tout l'état — texte, tri, disponibilité, page — vit dans l'URL
 * (`/recherche?q=gants&tri=prix-croissant&stock=1&page=2`) : une recherche se
 * partage, se met en favori, et l'assistant peut en ouvrir une toute prête.
 */
@Component({
  selector: 'app-search-page',
  imports: [FormsModule, RouterLink, ProductCard],
  templateUrl: './search-page.html',
})
export class SearchPage {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly searchApi = inject(SearchApi);
  /** Pour savoir si le tri « Mieux notés » a un sens. */
  protected readonly catalog = inject(CatalogService);

  protected readonly ellipsis = ELLIPSIS;

  private readonly params = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  protected readonly state = computed<SearchQuery>(() => {
    const params = this.params();
    const sort = params.get('tri') as CatalogSort | null;
    const page = Number.parseInt(params.get('page') ?? '1', 10);
    return {
      q: params.get('q') ?? '',
      sort: sort && SORTS.includes(sort) ? sort : 'pertinence',
      stockOnly: params.get('stock') === '1',
      page: Number.isFinite(page) && page > 0 ? page : 1,
      size: PAGE_SIZE,
    };
  });

  protected readonly query = computed(() => this.state().q);
  protected readonly draft = signal(this.route.snapshot.queryParamMap.get('q') ?? '');
  protected readonly view = signal<'grid' | 'list'>('list');

  constructor() {
    // Le champ suit l'URL : une recherche lancée depuis l'en-tête, ou le retour
    // arrière, change `q` sans recréer la page. Ne se déclenche qu'au changement
    // de `q`, jamais pendant la frappe.
    effect(() => {
      const q = this.query();
      untracked(() => this.draft.set(q));
    });
  }

  /** Une requête par changement d'URL ; la précédente est annulée. */
  protected readonly load = toSignal(
    toObservable(this.state).pipe(
      switchMap((state) =>
        this.searchApi.search(state).pipe(
          map((page): LoadState => ({ status: 'ready', page })),
          catchError(() => of<LoadState>({ status: 'error' })),
          startWith<LoadState>({ status: 'loading', page: null }),
        ),
      ),
      scan((previous: LoadState, next: LoadState): LoadState =>
        next.status === 'loading' && previous.status !== 'error'
          ? { status: 'loading', page: previous.page }
          : next,
      ),
    ),
    { initialValue: { status: 'loading', page: null } as LoadState },
  );

  protected readonly page = computed<ResultPage | null>(() => {
    const load = this.load();
    return load.status === 'error' ? null : load.page;
  });

  protected readonly total = computed(() => this.page()?.total ?? 0);
  protected readonly pages = computed(() =>
    paginationWindow(this.page()?.totalPages ?? 0, this.state().page),
  );

  /** Suggestions de reformulation issues des sous-catégories rencontrées. */
  protected readonly relatedTerms = computed(() => {
    const terms = new Set<string>();
    for (const product of this.page()?.items.slice(0, 12) ?? []) {
      if (product.subCategory) {
        terms.add(product.subCategory);
      }
    }
    return [...terms].slice(0, 5);
  });

  protected search(term?: string): void {
    const q = (term ?? this.draft()).trim();
    this.draft.set(q);
    this.update({ q: q || null, page: null });
  }

  protected setSort(sort: CatalogSort): void {
    this.update({ tri: sort === 'pertinence' ? null : sort, page: null });
  }

  protected toggleStock(): void {
    this.update({ stock: this.state().stockOnly ? null : 1, page: null });
  }

  protected goToPage(page: number): void {
    this.update({ page: page > 1 ? page : null });
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  private update(params: Params): void {
    this.router.navigate([], { relativeTo: this.route, queryParams: params, queryParamsHandling: 'merge' });
  }
}
