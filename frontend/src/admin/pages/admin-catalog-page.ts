import { Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { AdminCatalogApi, AdminCategory, AdminProduct, ArchivedProduct } from '../api/admin-catalog-api';
import { SITES } from '../../core/data/sites';
import { Category, Product, STOCK_LABELS, StockStatus } from '../../core/models/catalog';
import { CatalogService } from '../../core/services/catalog-service';
import { DirhamPipe } from '../../shared/pipes/dirham-pipe';
import { queryParamSignal } from '../../shared/utils/query-param';
import { ProductEditor } from './product-editor';

/** ?categorie= pour toutes les références d'une division, sans tri par catégorie. */
const ALL_CATEGORIES = 'toutes';

/** Carte cliquable : une division, ou une catégorie d'une division. */
interface GroupCard {
  count: number;
  /** Références qui ne sont pas « En stock ». */
  alerts: number;
}

interface DivisionCard extends GroupCard {
  division: Category;
  categories: number;
}

interface CategoryCard extends GroupCard {
  name: string;
}

/**
 * Catalogue en trois niveaux, portés par l'URL pour que « Précédent »
 * remonte d'un cran : les divisions, puis les catégories d'une division
 * (?division=), puis ses références (?division=&categorie=). Une recherche
 * (?q=) affiche les références trouvées dans le niveau courant.
 */
@Component({
  selector: 'app-admin-catalog-page',
  imports: [FormsModule, RouterLink, DirhamPipe, ProductEditor],
  templateUrl: './admin-catalog-page.html',
})
export class AdminCatalogPage {
  private readonly admin = inject(AdminCatalogApi);
  protected readonly catalog = inject(CatalogService);
  protected readonly stockLabels = STOCK_LABELS;
  /** Fiche publique : sur la boutique, un autre site. */
  protected readonly shopUrl = SITES.boutique;

  /** Référence ouverte dans l'éditeur : un slug, null pour une création, undefined fermé. */
  protected readonly editing = signal<string | null | undefined>(undefined);
  protected readonly categories = signal<AdminCategory[]>([]);
  /**
   * Marques proposées dans l'éditeur, celles encore sans référence comprises
   * (ajoutées depuis la page Marques). Vide si catalog-service ne répond pas :
   * on retombe alors sur les marques des produits chargés.
   */
  protected readonly brandNames = signal<string[]>([]);
  /** Références archivées, chargées à la demande. */
  protected readonly archived = signal<ArchivedProduct[] | null>(null);
  protected readonly busy = signal(false);
  protected readonly message = signal<{ kind: 'ok' | 'error'; text: string } | null>(null);

  /** Filtre texte, porté par l'URL (?q=) : la barre de la console peut le poser. */
  private readonly queryParam = queryParamSignal('q');
  protected readonly query = this.queryParam.value;
  /** Slug de la division ouverte, vide au premier niveau. */
  protected readonly division = queryParamSignal('division').value;
  /** Nom de la catégorie ouverte, ALL_CATEGORIES pour toute la division, vide sinon. */
  protected readonly category = queryParamSignal('categorie').value;
  protected readonly allCategories = ALL_CATEGORIES;
  protected readonly stockFilter = signal<StockStatus | 'tous'>('tous');
  /** Vidée à chaque changement de division ou de catégorie. */
  protected readonly selection = linkedSignal<string, Set<string>>({
    source: () => `${this.division()}|${this.category()}`,
    computation: () => new Set(),
  });

  protected readonly currentDivision = computed(() =>
    this.division() ? this.catalog.categoryById(this.division()) : undefined,
  );

  /** Les références s'affichent dans une catégorie, ou dès qu'une recherche est saisie. */
  protected readonly showProducts = computed(() => !!this.category() || !!this.query().trim());

  /** Références chargées, rangées par division puis par catégorie. */
  private readonly tree = computed(() => {
    const divisions = new Map<string, Map<string, Product[]>>();
    for (const product of this.catalog.products()) {
      let categories = divisions.get(product.categoryId);
      if (!categories) {
        categories = new Map();
        divisions.set(product.categoryId, categories);
      }
      const name = product.subCategory || 'Sans catégorie';
      const list = categories.get(name);
      if (list) {
        list.push(product);
      } else {
        categories.set(name, [product]);
      }
    }
    return divisions;
  });

  protected readonly divisionCards = computed<DivisionCard[]>(() =>
    this.catalog.categories().map((division) => {
      const categories = this.tree().get(division.id);
      const products = categories ? [...categories.values()].flat() : [];
      return {
        division,
        // Avant l'arrivée des références, le décompte annoncé par l'API.
        count: categories ? products.length : division.productCount,
        alerts: countAlerts(products),
        categories: categories?.size ?? division.subcategories?.length ?? 0,
      };
    }),
  );

  /**
   * Catégories de la division ouverte, les plus fournies d'abord. Celles
   * encore vides (connues du référentiel) suivent, pour y créer une référence.
   */
  protected readonly categoryCards = computed<CategoryCard[]>(() => {
    const division = this.division();
    if (!division) {
      return [];
    }
    const groups = this.tree().get(division) ?? new Map<string, Product[]>();
    const cards: CategoryCard[] = [...groups].map(([name, products]) => ({
      name,
      count: products.length,
      alerts: countAlerts(products),
    }));
    for (const category of this.categories()) {
      if (category.divisionSlug === division && !groups.has(category.name)) {
        cards.push({ name: category.name, count: 0, alerts: 0 });
      }
    }
    return cards.sort((a, b) => b.count - a.count || a.name.localeCompare(b.name, 'fr'));
  });

  /** Références du niveau courant, filtrées par la recherche et la disponibilité. */
  protected readonly filtered = computed(() => {
    const needle = this.query().toLowerCase().trim();
    const division = this.division();
    const category = this.category();
    return this.catalog.products().filter((product) => {
      if (division && product.categoryId !== division) {
        return false;
      }
      if (category && category !== ALL_CATEGORIES && (product.subCategory || 'Sans catégorie') !== category) {
        return false;
      }
      if (this.stockFilter() !== 'tous' && product.stockStatus !== this.stockFilter()) {
        return false;
      }
      if (!needle) {
        return true;
      }
      return (
        product.ref.toLowerCase().includes(needle) ||
        product.name.toLowerCase().includes(needle) ||
        (product.cas ?? '').includes(needle)
      );
    });
  });

  /** Où porte la recherche, pour le libellé du champ. */
  protected readonly scopeLabel = computed(() => {
    const category = this.category();
    if (category && category !== ALL_CATEGORIES) {
      return `dans « ${category} »`;
    }
    const division = this.currentDivision();
    return division ? `dans ${division.name}` : 'dans tout le catalogue';
  });

  /** Valorisation du stock au prix catalogue, affichée en tête d'écran. */
  protected readonly inventoryValue = computed(() =>
    this.catalog.products().reduce((total, product) => total + product.price * product.stockQty, 0),
  );

  protected readonly alerts = computed(
    () =>
      this.catalog.products().filter((product) => product.stockStatus !== 'in-stock').length,
  );

  constructor() {
    this.admin.categories().subscribe({
      next: (categories) => this.categories.set(categories),
      error: (error: Error) => this.message.set({ kind: 'error', text: error.message }),
    });
    this.admin.brands().subscribe({
      next: (brands) => this.brandNames.set(brands.map((brand) => brand.name)),
      error: () => this.brandNames.set([]),
    });
  }

  protected edit(slug: string | null): void {
    this.message.set(null);
    this.editing.set(slug);
  }

  /** Après une création, l'éditeur se rouvre sur la nouvelle fiche pour la compléter. */
  protected onCreated(slug: string): void {
    this.message.set({ kind: 'ok', text: 'Référence créée : complétez sa fiche, son prix et son stock.' });
    this.editing.set(slug);
  }

  protected onActiveChanged(product: AdminProduct): void {
    this.selection.update((current) => {
      const next = new Set(current);
      next.delete(product.variants[0]?.id ?? '');
      return next;
    });
    if (this.archived() !== null) {
      this.loadArchived();
    }
  }

  protected archive(product: Product): void {
    if (!confirm(`Archiver « ${product.shortName} » ? Elle disparaîtra du catalogue public, sans être effacée.`)) {
      return;
    }
    this.archiveAll([product]);
  }

  /** Archive toutes les références cochées, une à une. */
  protected archiveSelection(): void {
    const selected = this.catalog.products().filter((product) => this.selection().has(product.id));
    if (!selected.length || !confirm(`Archiver ${selected.length} référence(s) ? Elles disparaîtront du catalogue public.`)) {
      return;
    }
    this.archiveAll(selected);
  }

  private archiveAll(products: Product[]): void {
    this.busy.set(true);
    this.message.set(null);
    let remaining = products.length;
    let failures = 0;
    const finish = () => {
      if (--remaining > 0) {
        return;
      }
      this.busy.set(false);
      this.message.set(
        failures
          ? { kind: 'error', text: `${failures} référence(s) n'ont pas pu être archivées : catalog-service ne répond pas.` }
          : { kind: 'ok', text: `${products.length} référence(s) archivée(s). Elles restent restaurables plus bas.` },
      );
      if (this.archived() !== null) {
        this.loadArchived();
      }
    };
    for (const product of products) {
      this.admin.setActive(product.slug, false).subscribe({
        next: () => {
          this.catalog.removeBySlug(product.slug);
          this.selection.update((current) => {
            const next = new Set(current);
            next.delete(product.id);
            return next;
          });
          finish();
        },
        error: () => {
          failures++;
          finish();
        },
      });
    }
  }

  protected loadArchived(): void {
    this.admin.archived().subscribe({
      next: (archived) => this.archived.set(archived),
      error: (error: Error) => this.message.set({ kind: 'error', text: error.message }),
    });
  }

  protected restore(item: ArchivedProduct): void {
    this.admin.setActive(item.slug, true).subscribe({
      next: () => {
        this.catalog.refresh(item.slug);
        this.archived.update((list) => (list ?? []).filter((candidate) => candidate.slug !== item.slug));
        this.message.set({ kind: 'ok', text: `« ${item.name} » est de retour au catalogue.` });
      },
      error: (error: Error) => this.message.set({ kind: 'error', text: error.message }),
    });
  }

  /**
   * Export de la liste filtrée, au format attendu par Excel en France et au
   * Maroc : point-virgule, virgule décimale, UTF-8 avec BOM pour les accents.
   */
  protected exportCsv(): void {
    const header = ['Référence', 'Désignation', 'Marque', 'Division', 'Catégorie', 'CAS', 'Prix HT', 'Stock', 'Disponibilité'];
    const rows = this.filtered().map((product) => [
      product.ref,
      product.name,
      product.brand,
      this.catalog.categoryById(product.categoryId)?.name ?? product.categoryId,
      product.subCategory,
      product.cas ?? '',
      product.price.toFixed(2).replace('.', ','),
      String(product.stockQty),
      this.stockLabels[product.stockStatus],
    ]);
    const csv = [header, ...rows]
      .map((row) => row.map((cell) => `"${String(cell).replaceAll('"', '""')}"`).join(';'))
      .join('\r\n');
    const url = URL.createObjectURL(new Blob(['\ufeff' + csv], { type: 'text/csv;charset=utf-8' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = `catalogue-labeco-${new Date().toISOString().slice(0, 10)}.csv`;
    link.click();
    URL.revokeObjectURL(url);
  }

  protected setQuery(value: string): void {
    this.queryParam.set(value);
  }

  protected toggleSelection(id: string): void {
    this.selection.update((current) => {
      const next = new Set(current);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  }

  protected toggleAll(): void {
    this.selection.update((current) =>
      current.size === this.filtered().length
        ? new Set<string>()
        : new Set(this.filtered().map((product) => product.id)),
    );
  }

  protected plural(count: number, word: string): string {
    return `${count} ${word}${count > 1 ? 's' : ''}`;
  }

  protected palette(product: Product): string {
    switch (product.stockStatus) {
      case 'in-stock':
        return 'bg-emerald-500/10 text-emerald-700';
      case 'low-stock':
        return 'bg-amber-500/10 text-amber-700';
      case 'on-order':
        return 'bg-secondary-container text-on-secondary-container';
      case 'average-delay':
        return 'bg-sky-500/10 text-sky-800';
      default:
        return 'bg-red-500/10 text-red-700';
    }
  }
}

/** Un délai moyen est un mode de vente normal, pas une alerte de stock. */
function countAlerts(products: Product[]): number {
  return products.filter(
    (product) => product.stockStatus !== 'in-stock' && product.stockStatus !== 'average-delay',
  ).length;
}
