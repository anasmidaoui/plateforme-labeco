import { Component, computed, inject, linkedSignal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { INVOICE_STATUS_LABELS, InvoiceStatus } from '../../../core/models/billing';
import {
  ORDER_STATUS_LABELS,
  OrderStatus,
  QUOTE_STATUS_LABELS,
  QuoteStatus,
} from '../../../core/models/commerce';
import { Product } from '../../../core/models/catalog';
import { AuthService } from '../../../core/services/auth-service';
import { BillingService } from '../../../core/services/billing-service';
import { CartService } from '../../../core/services/cart-service';
import { CatalogService } from '../../../core/services/catalog-service';
import { CommerceService } from '../../../core/services/commerce-service';
import { FavoritesService } from '../../../core/services/favorites-service';
import { DirhamPipe } from '../../../shared/pipes/dirham-pipe';
import { StockBadge } from '../../../shared/ui/stock-badge';
import { DeliverySites } from './delivery-sites';

type AccountSection = 'tableau-de-bord' | 'commandes' | 'factures' | 'devis' | 'favoris' | 'documents' | 'sites';

@Component({
  selector: 'app-account-page',
  imports: [RouterLink, DirhamPipe, StockBadge, DeliverySites],
  templateUrl: './account-page.html',
})
export class AccountPage {
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  protected readonly auth = inject(AuthService);
  protected readonly commerce = inject(CommerceService);
  protected readonly billing = inject(BillingService);
  protected readonly favorites = inject(FavoritesService);
  private readonly catalog = inject(CatalogService);
  private readonly cart = inject(CartService);

  protected readonly orderLabels = ORDER_STATUS_LABELS;
  protected readonly quoteLabels = QUOTE_STATUS_LABELS;
  protected readonly invoiceLabels = INVOICE_STATUS_LABELS;
  protected readonly Math = Math;

  protected readonly menu: { id: AccountSection; label: string; icon: string }[] = [
    { id: 'tableau-de-bord', label: 'Mon tableau de bord', icon: 'dashboard' },
    { id: 'commandes', label: 'Commandes & suivis', icon: 'inventory_2' },
    { id: 'factures', label: 'Factures & encours', icon: 'receipt_long' },
    { id: 'devis', label: 'Devis proforma & offres', icon: 'request_quote' },
    { id: 'favoris', label: 'Mes favoris', icon: 'bookmark' },
    { id: 'documents', label: 'Protocoles & FDS lots', icon: 'verified_user' },
    { id: 'sites', label: 'Sites de livraison', icon: 'location_on' },
  ];

  private readonly sectionParam = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  /**
   * Section ouverte : ?section=favoris (lien de l'en-tête), ?section=factures
   * (retour d'une facture), sinon le tableau de bord. Suit l'URL même quand
   * la page est déjà affichée.
   */
  protected readonly section = linkedSignal<AccountSection>(() => {
    const wanted = this.sectionParam().get('section');
    return this.menu.some((entry) => entry.id === wanted) ? (wanted as AccountSection) : 'tableau-de-bord';
  });

  /** Produits favoris dans l'ordre d'ajout ; ceux retirés du catalogue sont comptés à part. */
  protected readonly favoriteProducts = computed(() => {
    const byId = new Map(this.catalog.products().map((product) => [product.id, product]));
    return this.favorites
      .ids()
      .map((id) => byId.get(id))
      .filter((product): product is Product => !!product);
  });

  protected readonly missingFavorites = computed(
    () => this.favorites.count() - this.favoriteProducts().length,
  );

  /** Délai de paiement en clair, d'après les conditions accordées au laboratoire. */
  protected readonly paymentTerms = computed(() => {
    const days = this.auth.user()?.paymentTermsDays ?? 0;
    return days > 0 ? `Paiement à ${days} jours` : 'Paiement à la commande';
  });

  /**
   * Encours consommé : factures émises non réglées, d'après billing-service.
   * Sans réponse du service, on retombe sur la valeur du profil.
   */
  protected readonly creditUsed = computed(
    () => this.billing.outstanding()?.outstandingTtc ?? this.auth.user()?.creditUsed ?? 0,
  );

  protected readonly unpaidInvoices = computed(() =>
    this.billing.invoices().filter((invoice) => invoice.status === 'emise' || invoice.status === 'en-retard'),
  );

  protected readonly openOrders = computed(() =>
    this.commerce.myOrders().filter((order) => !['livree', 'annulee'].includes(order.status)),
  );

  protected readonly pendingQuotes = computed(() =>
    this.commerce.myQuotes().filter((quote) => quote.status !== 'expiree'),
  );

  /** Dépense cumulée hors commandes annulées, affichée sur le tableau de bord. */
  protected readonly yearlySpend = computed(() =>
    this.commerce
      .myOrders()
      .filter((order) => order.status !== 'annulee')
      .reduce((total, order) => total + order.totalHt, 0),
  );

  protected addToCart(product: Product): void {
    this.cart.add(product);
  }

  protected statusPalette(status: OrderStatus): string {
    switch (status) {
      case 'livree':
        return 'bg-emerald-500/10 text-emerald-700';
      case 'annulee':
        return 'bg-red-500/10 text-red-700';
      case 'expediee':
        return 'bg-secondary-container text-on-secondary-container';
      case 'en-attente':
        return 'bg-amber-500/10 text-amber-700';
      default:
        return 'bg-surface-container-high text-on-surface-variant';
    }
  }

  protected invoicePalette(status: InvoiceStatus): string {
    switch (status) {
      case 'payee':
        return 'bg-emerald-500/10 text-emerald-700';
      case 'en-retard':
        return 'bg-red-500/10 text-red-700';
      case 'annulee':
        return 'bg-surface-container-high text-on-surface-variant';
      default:
        return 'bg-amber-500/10 text-amber-700';
    }
  }

  protected quotePalette(status: QuoteStatus): string {
    switch (status) {
      case 'acceptee':
        return 'bg-emerald-500/10 text-emerald-700';
      case 'expiree':
        return 'bg-red-500/10 text-red-700';
      case 'en-negociation':
        return 'bg-amber-500/10 text-amber-700';
      default:
        return 'bg-secondary-container text-on-secondary-container';
    }
  }

  protected logout(): void {
    this.auth.logout();
    this.router.navigate(['/']);
  }
}
