import {
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { FormBuilder, FormsModule, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable, concatMap, forkJoin, map, of } from 'rxjs';

import {
  AdminCatalogApi,
  AdminCategory,
  AdminWarehouse,
  AdminProduct,
  PriceHistoryEntry,
  StockView,
  WarehouseStockInput,
} from '../api/admin-catalog-api';
import { Product, STOCK_LABELS } from '../../core/models/catalog';
import { CatalogService } from '../../core/services/catalog-service';
import { DirhamPipe } from '../../shared/pipes/dirham-pipe';

type EditorTab = 'fiche' | 'prix-stock';

/** Une ligne par valeur dans les champs « points forts » et « mots-clés ». */
const toLines = (text: string): string[] =>
  text
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean);

/**
 * Éditeur d'une référence, en panneau latéral de la console.
 *
 * - `slug` renseigné : modification de la fiche, du prix et du stock de chaque
 *   conditionnement, archivage ;
 * - `slug` à null : création d'une fiche et de son premier conditionnement.
 *
 * Chaque enregistrement est reporté aussitôt sur la liste chargée par la
 * boutique (CatalogService), sans tout recharger.
 */
@Component({
  selector: 'app-product-editor',
  imports: [ReactiveFormsModule, FormsModule, DirhamPipe],
  templateUrl: './product-editor.html',
})
export class ProductEditor {
  readonly slug = input<string | null>(null);
  readonly categories = input.required<AdminCategory[]>();
  readonly brands = input<string[]>([]);

  readonly closed = output<void>();
  /** Fiche créée : la console rouvre l'éditeur dessus. */
  readonly created = output<string>();
  /** Archivée ou restaurée. */
  readonly activeChanged = output<AdminProduct>();

  private readonly api = inject(AdminCatalogApi);
  private readonly catalog = inject(CatalogService);
  private readonly fb = inject(FormBuilder);

  protected readonly stockLabels = STOCK_LABELS;
  protected readonly tabs: { id: EditorTab; label: string }[] = [
    { id: 'fiche', label: 'Fiche produit' },
    { id: 'prix-stock', label: 'Prix & stock' },
  ];
  protected readonly tab = signal<EditorTab>('fiche');
  protected readonly product = signal<AdminProduct | null>(null);
  protected readonly loading = signal(false);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  protected readonly creating = computed(() => this.slug() === null);

  /** Catégories regroupées par division, pour le menu déroulant. */
  protected readonly divisions = computed(() => {
    const groups = new Map<string, AdminCategory[]>();
    for (const category of this.categories()) {
      groups.set(category.divisionName, [...(groups.get(category.divisionName) ?? []), category]);
    }
    return [...groups.entries()].map(([name, categories]) => ({ name, categories }));
  });

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(300)]],
    shortName: ['', [Validators.required, Validators.maxLength(160)]],
    brand: ['', Validators.maxLength(120)],
    categorySlug: ['', Validators.required],
    cas: ['', Validators.pattern(/^\s*(\d{2,7}-\d{2}-\d)?\s*$/)],
    formula: ['', Validators.maxLength(120)],
    purity: ['', Validators.maxLength(120)],
    description: ['', Validators.maxLength(20000)],
    highlights: [''],
    keywords: [''],
    isNew: [false],
    isPromo: [false],
    // Création seulement : premier conditionnement, son prix et son stock.
    ref: [''],
    packaging: [''],
    unit: [''],
    price: [null as number | null, Validators.min(0.01)],
    stock: [null as number | null, Validators.min(0)],
    /** Dépôt du stock initial, parmi ceux créés dans la page Dépôts. */
    stockWarehouse: [''],
  });

  /** Dépôts existants, pour le stock initial d'une création. */
  protected readonly warehouses = signal<AdminWarehouse[]>([]);

  // --- Prix & stock d'un conditionnement -----------------------------------
  protected readonly variantId = signal<string | null>(null);
  protected readonly variant = computed(
    () => this.product()?.variants.find((variant) => variant.id === this.variantId()) ?? null,
  );
  protected readonly price = signal<number | null>(null);
  protected readonly priceHistory = signal<PriceHistoryEntry[]>([]);
  protected readonly tiers = signal<{ minQty: number; unitPrice: number }[]>([]);
  protected readonly stock = signal<StockView | null>(null);
  protected readonly stockDraft = signal<WarehouseStockInput[]>([]);
  /** « Délai moyen : N j » quand le stock est épuisé ; réglé pour tout le produit. */
  protected readonly averageDelayEnabled = signal(false);
  protected readonly averageDelayDays = signal(5);

  constructor() {
    effect(() => {
      const slug = this.slug();
      untracked(() => this.open(slug));
    });
    this.api.warehouses().subscribe({
      next: (warehouses) => {
        this.warehouses.set(warehouses);
        if (!this.form.controls.stockWarehouse.value && warehouses.length) {
          this.form.controls.stockWarehouse.setValue(warehouses[0].code);
        }
      },
      // Sans la liste, la fiche se crée quand même ; le stock se saisira ensuite.
      error: () => this.warehouses.set([]),
    });
  }

  private open(slug: string | null): void {
    this.error.set(null);
    this.notice.set(null);
    this.tab.set('fiche');
    this.product.set(null);
    this.form.reset();
    const required = slug === null ? [Validators.required] : [];
    for (const name of ['ref', 'packaging'] as const) {
      this.form.controls[name].setValidators(required);
      this.form.controls[name].updateValueAndValidity();
    }
    if (slug === null) {
      return;
    }
    this.loading.set(true);
    this.api.product(slug).subscribe({
      next: (product) => {
        this.loading.set(false);
        this.fill(product);
        this.selectVariant(product.variants[0]?.id ?? null);
      },
      error: (error: Error) => {
        this.loading.set(false);
        this.error.set(error.message);
      },
    });
  }

  private fill(product: AdminProduct): void {
    this.product.set(product);
    this.form.patchValue({
      name: product.name,
      shortName: product.shortName,
      brand: product.brand,
      categorySlug: product.categorySlug,
      cas: product.cas ?? '',
      formula: product.formula ?? '',
      purity: product.purity ?? '',
      description: product.description ?? '',
      highlights: product.highlights.join('\n'),
      keywords: product.keywords.join('\n'),
      isNew: product.isNew,
      isPromo: product.isPromo,
    });
    this.form.markAsPristine();
  }

  protected invalid(name: keyof typeof this.form.controls): boolean {
    const control = this.form.controls[name];
    return control.invalid && (control.touched || control.dirty);
  }

  // --- Fiche ---------------------------------------------------------------

  protected save(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.saving()) {
      return;
    }
    this.error.set(null);
    this.notice.set(null);
    this.saving.set(true);
    const value = this.form.getRawValue();

    if (this.creating()) {
      this.createProduct(value);
      return;
    }
    const slug = this.slug()!;
    this.api
      .update(slug, {
        name: value.name,
        shortName: value.shortName,
        brand: value.brand,
        categorySlug: value.categorySlug,
        cas: value.cas.trim(),
        formula: value.formula,
        purity: value.purity,
        description: value.description,
        highlights: toLines(value.highlights),
        keywords: toLines(value.keywords),
        isNew: value.isNew,
        isPromo: value.isPromo,
      })
      .subscribe({
        next: (product) => {
          this.saving.set(false);
          this.fill(product);
          this.catalog.patchBySlug(product.slug, this.toCatalog(product));
          this.notice.set('Fiche enregistrée : la boutique affiche déjà les modifications.');
        },
        error: (error: Error) => {
          this.saving.set(false);
          this.error.set(error.message);
        },
      });
  }

  private createProduct(value: ReturnType<typeof this.form.getRawValue>): void {
    this.api
      .create({
        name: value.name,
        shortName: value.shortName,
        brand: value.brand,
        categorySlug: value.categorySlug,
        cas: value.cas.trim(),
        formula: value.formula,
        description: value.description,
        ref: value.ref,
        packaging: value.packaging,
        unit: value.unit,
      })
      .pipe(
        // Puis le prix et le stock initiaux, chacun chez le service qui le possède.
        concatMap((product) => {
          const variantId = product.variants[0]?.id;
          const steps: Observable<unknown>[] = [];
          if (variantId && value.price) {
            steps.push(this.api.setPrice(variantId, value.price));
          }
          if (variantId && value.stockWarehouse && value.stock !== null && value.stock >= 0) {
            steps.push(
              this.api.setStock(variantId, [
                {
                  code: value.stockWarehouse,
                  qtyOnHand: value.stock,
                  lowStockThreshold: 5,
                  leadTime: '48h',
                  restockEta: null,
                },
              ]),
            );
          }
          return (steps.length ? forkJoin(steps) : of([])).pipe(map(() => product));
        }),
      )
      .subscribe({
        next: (product) => {
          this.saving.set(false);
          this.catalog.refresh(product.slug);
          this.created.emit(product.slug);
        },
        error: (error: Error) => {
          this.saving.set(false);
          this.error.set(error.message);
        },
      });
  }

  /** Champs de la liste de la boutique touchés par la fiche. */
  private toCatalog(product: AdminProduct): Partial<Product> {
    return {
      name: product.name,
      shortName: product.shortName,
      brand: product.brand,
      categoryId: product.divisionSlug,
      subCategory: product.categoryName,
      cas: product.cas || undefined,
      formula: product.formula || undefined,
      purity: product.purity || undefined,
      description: product.description ?? '',
      highlights: product.highlights,
      keywords: product.keywords,
      isNew: product.isNew,
      isPromo: product.isPromo,
    };
  }

  // --- Archivage -------------------------------------------------------------

  protected toggleActive(): void {
    const product = this.product();
    if (!product || this.saving()) {
      return;
    }
    const archiving = product.active;
    if (
      archiving &&
      !confirm(`Archiver « ${product.shortName} » ? Elle disparaîtra du catalogue public.`)
    ) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.api.setActive(product.slug, !archiving).subscribe({
      next: (updated) => {
        this.saving.set(false);
        this.product.set(updated);
        if (archiving) {
          this.catalog.removeBySlug(updated.slug);
        } else {
          this.catalog.refresh(updated.slug);
        }
        this.notice.set(archiving ? 'Référence archivée.' : 'Référence restaurée au catalogue.');
        this.activeChanged.emit(updated);
      },
      error: (error: Error) => {
        this.saving.set(false);
        this.error.set(error.message);
      },
    });
  }

  // --- Prix & stock ----------------------------------------------------------

  protected selectVariant(variantId: string | null): void {
    this.variantId.set(variantId);
    this.price.set(null);
    this.priceHistory.set([]);
    this.tiers.set([]);
    this.stock.set(null);
    this.stockDraft.set([]);
    if (!variantId) {
      return;
    }
    this.api.priceHistory(variantId).subscribe({
      next: (history) => {
        this.priceHistory.set(history);
        this.price.set(history.find((entry) => !entry.validTo)?.amountHt ?? null);
      },
      error: (error: Error) => this.error.set(error.message),
    });
    this.api.stock(variantId).subscribe({
      next: (stock) => this.showStock(stock),
      error: (error: Error) => this.error.set(error.message),
    });
  }

  private showStock(stock: StockView): void {
    this.stock.set(stock);
    this.averageDelayEnabled.set(stock.averageDelayDays !== null && stock.averageDelayDays !== undefined);
    if (stock.averageDelayDays) {
      this.averageDelayDays.set(stock.averageDelayDays);
    }
    this.stockDraft.set(
      stock.warehouses.map((warehouse) => ({
        code: warehouse.code,
        qtyOnHand: warehouse.qtyOnHand,
        lowStockThreshold: warehouse.lowStockThreshold,
        leadTime: warehouse.leadTime,
        restockEta: warehouse.restockEta ?? null,
      })),
    );
  }

  protected setDraft(
    index: number,
    field: keyof WarehouseStockInput,
    value: string | number | null,
  ): void {
    this.stockDraft.update((rows) =>
      rows.map((row, i) =>
        i === index
          ? {
              ...row,
              [field]:
                field === 'qtyOnHand' || field === 'lowStockThreshold'
                  ? Math.max(0, Math.round(Number(value) || 0))
                  : field === 'restockEta'
                    ? value || null
                    : value,
            }
          : row,
      ),
    );
  }

  protected savePrice(): void {
    const variant = this.variant();
    const amount = this.price();
    if (!variant || amount === null || !(amount > 0) || this.saving()) {
      this.error.set('Saisissez un prix HT supérieur à zéro.');
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.api
      .setPrice(variant.id, amount)
      .pipe(
        concatMap((price) =>
          this.api.priceHistory(variant.id).pipe(map((history) => ({ price, history }))),
        ),
      )
      .subscribe({
        next: ({ price, history }) => {
          this.saving.set(false);
          this.tiers.set(price.tiers);
          this.priceHistory.set(history);
          this.patchListedVariant(variant.ref, { price: price.amountHt, priceTiers: price.tiers });
          this.notice.set(`Prix de ${variant.ref} enregistré ; le barème dégressif suit.`);
        },
        error: (error: Error) => {
          this.saving.set(false);
          this.error.set(error.message);
        },
      });
  }

  protected saveStock(): void {
    const variant = this.variant();
    if (!variant || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.api.setStock(variant.id, this.stockDraft()).subscribe({
      next: (stock) => {
        this.saving.set(false);
        this.showStock(stock);
        this.patchListedVariant(variant.ref, {
          stockStatus: stock.stockStatus,
          stockQty: stock.qtyAvailable,
        });
        this.notice.set(
          `Stock de ${variant.ref} enregistré : ${this.stockLabels[stock.stockStatus].toLowerCase()}.`,
        );
      },
      error: (error: Error) => {
        this.saving.set(false);
        this.error.set(error.message);
      },
    });
  }

  /**
   * Délai moyen du produit : écrit pour chacun de ses conditionnements, puis
   * la pastille du conditionnement affiché est relue (elle en dépend).
   */
  protected saveAverageDelay(): void {
    const product = this.product();
    const variant = this.variant();
    if (!product || !variant || this.saving()) {
      return;
    }
    const days = Math.round(Number(this.averageDelayDays()));
    if (this.averageDelayEnabled() && !(days >= 1 && days <= 365)) {
      this.error.set('Le délai moyen doit être compris entre 1 et 365 jours.');
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.api
      .setAverageDelay(
        product.variants.map((candidate) => candidate.id),
        this.averageDelayEnabled() ? days : null,
      )
      .pipe(concatMap(() => this.api.stock(variant.id)))
      .subscribe({
        next: (stock) => {
          this.saving.set(false);
          this.showStock(stock);
          this.patchListedVariant(variant.ref, {
            stockStatus: stock.stockStatus,
            stockQty: stock.qtyAvailable,
            ...(stock.stockStatus === 'average-delay' ? { leadTime: `${stock.averageDelayDays} j` } : {}),
          });
          this.notice.set(
            stock.averageDelayDays
              ? `Délai moyen de ${stock.averageDelayDays} j enregistré : affiché dès que le stock est épuisé.`
              : 'Délai moyen retiré : sans stock, le produit redevient « Rupture » ou « Sur commande ».',
          );
        },
        error: (error: Error) => {
          this.saving.set(false);
          this.error.set(error.message);
        },
      });
  }

  /** La liste de la boutique montre un conditionnement par produit : on ne la touche que pour celui-là. */
  private patchListedVariant(ref: string, changes: Partial<Product>): void {
    const listed = this.catalog.productByRef(ref);
    if (listed) {
      this.catalog.patchBySlug(listed.slug, changes);
    }
  }

  protected close(): void {
    this.closed.emit();
  }
}
