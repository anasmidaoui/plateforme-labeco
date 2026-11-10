import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { Observable, Subscription, catchError, forkJoin, map, of, switchMap } from 'rxjs';

import { SITES } from '../../core/data/sites';
import { ORDER_STATUS_LABELS, PAYMENT_LABELS, PaymentMethod } from '../../core/models/commerce';
import { STOCK_LABELS } from '../../core/models/catalog';
import { BillingService } from '../../core/services/billing-service';
import { CatalogService } from '../../core/services/catalog-service';
import { CommerceService } from '../../core/services/commerce-service';
import { DirhamPipe } from '../../shared/pipes/dirham-pipe';
import { AdminCatalogApi, AdminProduct, ArchivedProduct, StockView } from '../api/admin-catalog-api';
import {
  AdminHistoryApi,
  OrderHistory,
  ProductHistory,
  StockEvent,
} from '../api/admin-history-api';
import {
  TimelineEntry,
  Tone,
  VariantPrices,
  formatWhen,
  orderTimeline,
  productTimeline,
  stockTimeline,
} from './history-timeline';

type HistoryType = 'commande' | 'produit' | 'stock';

interface ProductChoice {
  slug: string;
  name: string;
  ref: string;
  brand: string;
  archived: boolean;
}

const normalize = (value: string): string =>
  value.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase().trim();

/**
 * Historique de la console. On choisit d'abord quoi consulter (une commande,
 * un produit, un stock), puis lequel ; la page assemble alors ce que chaque
 * service a gardé : étapes et auteurs (order-service), modifications de fiche
 * (catalog-service), prix (pricing-service), mouvements (inventory-service),
 * factures (billing-service). Tout l'état est dans l'URL : on peut partager le lien.
 */
@Component({
  selector: 'app-admin-history-page',
  imports: [FormsModule, DirhamPipe],
  templateUrl: './admin-history-page.html',
})
export class AdminHistoryPage {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly api = inject(AdminHistoryApi);
  private readonly adminCatalog = inject(AdminCatalogApi);
  private readonly catalog = inject(CatalogService);
  protected readonly commerce = inject(CommerceService);
  private readonly billing = inject(BillingService);

  protected readonly shopUrl = SITES.boutique;
  protected readonly stockLabels = STOCK_LABELS;
  protected readonly orderStatusLabels = ORDER_STATUS_LABELS;
  protected readonly formatWhen = formatWhen;

  protected readonly types = [
    {
      id: 'commande' as HistoryType,
      icon: 'receipt_long',
      title: 'Une commande',
      text: 'Passage, validation, préparation, expédition, livraison et facture : chaque étape datée, avec son auteur.',
    },
    {
      id: 'produit' as HistoryType,
      icon: 'inventory_2',
      title: 'Un produit',
      text: 'Création de la fiche, modifications champ par champ, archivage et évolution des prix.',
    },
    {
      id: 'stock' as HistoryType,
      icon: 'warehouse',
      title: 'Un stock',
      text: 'Saisies par dépôt, délai moyen, réservations, sorties et retours liés aux commandes.',
    },
  ];

  // --- État, tiré de l'URL ------------------------------------------------------------
  private readonly params = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  protected readonly type = computed<HistoryType | null>(() => {
    const value = this.params().get('type');
    return value === 'commande' || value === 'produit' || value === 'stock' ? value : null;
  });
  protected readonly id = computed(() => this.params().get('id') ?? '');
  private readonly variantParam = computed(() => this.params().get('variante') ?? '');

  protected readonly search = signal('');

  // --- Étape 2 : choisir la commande ou le produit ------------------------------------------
  protected readonly orderChoices = computed(() => {
    const query = normalize(this.search());
    return [...this.commerce.orders()]
      .filter(
        (order) =>
          !query ||
          normalize(`${order.reference} ${order.customerCompany} ${order.customerName}`).includes(query),
      )
      .sort((a, b) => b.date.localeCompare(a.date) || b.reference.localeCompare(a.reference))
      .slice(0, 40);
  });

  private readonly archived = signal<ArchivedProduct[]>([]);

  protected readonly productChoices = computed<ProductChoice[]>(() => {
    const words = normalize(this.search()).split(/\s+/).filter(Boolean);
    if (!words.length || words.join('').length < 2) {
      return [];
    }
    const matches = (text: string) => words.every((word) => normalize(text).includes(word));
    const active: ProductChoice[] = this.catalog
      .products()
      .filter((product) =>
        matches(`${product.name} ${product.shortName} ${product.ref} ${product.brand} ${product.cas ?? ''}`),
      )
      .map((product) => ({
        slug: product.slug,
        name: product.name,
        ref: product.ref,
        brand: product.brand,
        archived: false,
      }));
    const archived: ProductChoice[] = this.archived()
      .filter((product) => matches(`${product.name} ${product.ref ?? ''} ${product.brand}`))
      .map((product) => ({
        slug: product.slug,
        name: product.name,
        ref: product.ref ?? '',
        brand: product.brand,
        archived: true,
      }));
    return [...active, ...archived].slice(0, 30);
  });

  // --- Étape 3 : le détail ------------------------------------------------------------
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly orderData = signal<{ history: OrderHistory; stock: StockEvent[] } | null>(null);
  protected readonly productData = signal<{
    history: ProductHistory;
    product: AdminProduct | null;
    prices: VariantPrices[];
  } | null>(null);
  protected readonly stockData = signal<{
    product: AdminProduct;
    variantId: string;
    stock: StockView | null;
    events: StockEvent[];
  } | null>(null);

  /** Recalculées quand les factures ou les commandes arrivent après l'historique. */
  protected readonly entries = computed<TimelineEntry[]>(() => {
    const order = this.orderData();
    if (order) {
      const invoices = this.billing
        .invoices()
        .filter((invoice) => invoice.orderId === String(order.history.order.id));
      return orderTimeline(order.history, order.stock, invoices);
    }
    const product = this.productData();
    if (product) {
      return productTimeline(product.history, product.prices);
    }
    const stock = this.stockData();
    if (stock) {
      return stockTimeline(stock.events, (orderId) => this.orderReference(orderId));
    }
    return [];
  });

  /** Libellé du fil d'Ariane : référence de la commande ou nom du produit. */
  protected readonly subject = computed(() => {
    const order = this.orderData();
    if (order) {
      return order.history.order.reference;
    }
    return this.productData()?.history.name ?? this.stockData()?.product.name ?? '';
  });

  protected readonly selectedVariant = computed(() => {
    const data = this.stockData();
    return data?.product.variants.find((variant) => variant.id === data.variantId) ?? null;
  });

  private request?: Subscription;

  constructor() {
    effect(() => {
      const type = this.type();
      const id = this.id();
      const variant = this.variantParam();
      untracked(() => this.load(type, id, variant));
    });
    // Fiches archivées : absentes du catalogue public, mais leur historique compte.
    this.adminCatalog
      .archived()
      .pipe(catchError(() => of([] as ArchivedProduct[])))
      .subscribe((archived) => this.archived.set(archived));
  }

  // --- Navigation (tout passe par l'URL) -------------------------------------------------
  protected chooseType(type: HistoryType): void {
    this.search.set('');
    this.navigate({ type, id: null, variante: null });
  }

  protected choose(id: string | number): void {
    this.navigate({ id: String(id), variante: null });
  }

  protected chooseVariant(variantId: string): void {
    this.navigate({ variante: variantId });
  }

  protected back(): void {
    this.navigate({ id: null, variante: null });
  }

  protected openOrder(orderId: number): void {
    this.search.set('');
    this.navigate({ type: 'commande', id: String(orderId), variante: null });
  }

  private navigate(queryParams: Record<string, string | null>): void {
    this.router.navigate([], { relativeTo: this.route, queryParams, queryParamsHandling: 'merge' });
  }

  // --- Chargement ------------------------------------------------------------------------
  private load(type: HistoryType | null, id: string, variant: string): void {
    this.request?.unsubscribe();
    this.error.set(null);
    this.orderData.set(null);
    this.productData.set(null);
    this.stockData.set(null);
    if (!type || !id) {
      this.loading.set(false);
      return;
    }
    this.loading.set(true);
    const source: Observable<void> =
      type === 'commande'
        ? this.loadOrder(id)
        : type === 'produit'
          ? this.loadProduct(id)
          : this.loadStock(id, variant);
    this.request = source.subscribe({
      next: () => this.loading.set(false),
      error: (error: Error) => {
        this.loading.set(false);
        this.error.set(error.message);
      },
    });
  }

  private loadOrder(id: string): Observable<void> {
    return forkJoin({
      history: this.api.order(id),
      // Sans inventory-service, la commande s'affiche quand même, sans ses mouvements.
      stock: this.api.orderStock(id).pipe(catchError(() => of([] as StockEvent[]))),
    }).pipe(map((data) => this.orderData.set(data)));
  }

  private loadProduct(slug: string): Observable<void> {
    return forkJoin({
      history: this.api.product(slug),
      product: this.adminCatalog.product(slug).pipe(catchError(() => of(null))),
    }).pipe(
      switchMap(({ history, product }) => {
        const variants = product?.variants ?? [];
        const prices: Observable<VariantPrices[]> = variants.length
          ? forkJoin(
              variants.map((variant) =>
                this.adminCatalog.priceHistory(variant.id).pipe(
                  map((entries) => ({ ref: variant.ref, entries })),
                  catchError(() => of({ ref: variant.ref, entries: [] })),
                ),
              ),
            )
          : of([]);
        return prices.pipe(map((list) => this.productData.set({ history, product, prices: list })));
      }),
    );
  }

  private loadStock(slug: string, variantId: string): Observable<void> {
    return this.adminCatalog.product(slug).pipe(
      switchMap((product) => {
        const chosen = product.variants.find((variant) => variant.id === variantId) ?? product.variants[0];
        if (!chosen) {
          this.stockData.set({ product, variantId: '', stock: null, events: [] });
          return of(undefined);
        }
        return forkJoin({
          stock: this.adminCatalog.stock(chosen.id).pipe(catchError(() => of(null))),
          events: this.api.stock(chosen.id),
        }).pipe(map(({ stock, events }) => this.stockData.set({ product, variantId: chosen.id, stock, events })));
      }),
    );
  }

  // --- Affichage --------------------------------------------------------------------------
  protected orderReference(orderId: number): string {
    return this.commerce.orders().find((order) => order.id === String(orderId))?.reference ?? `n° ${orderId}`;
  }

  protected paymentLabel(method: string): string {
    return PAYMENT_LABELS[method as PaymentMethod] ?? method;
  }

  protected toneClass(tone: Tone): string {
    switch (tone) {
      case 'success':
        return 'bg-emerald-500 text-white';
      case 'info':
        return 'bg-sky-600 text-white';
      case 'warning':
        return 'bg-amber-500 text-white';
      case 'danger':
        return 'bg-error text-on-error';
      case 'neutral':
        return 'bg-outline text-white';
      default:
        return 'bg-primary text-on-primary';
    }
  }

  protected statusClass(status: string): string {
    switch (status) {
      case 'livree':
        return 'bg-emerald-500/10 text-emerald-700';
      case 'annulee':
        return 'bg-error-container text-on-error-container';
      case 'en-attente':
        return 'bg-amber-500/10 text-amber-700';
      default:
        return 'bg-secondary-container text-on-secondary-container';
    }
  }
}
