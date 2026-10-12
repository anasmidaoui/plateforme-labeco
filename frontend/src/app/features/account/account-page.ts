import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { INVOICE_STATUS_LABELS, InvoiceStatus } from '../../../core/models/billing';
import {
  ORDER_STATUS_LABELS,
  OrderStatus,
  QUOTE_STATUS_LABELS,
  QuoteStatus,
} from '../../../core/models/commerce';
import { AuthService } from '../../../core/services/auth-service';
import { BillingService } from '../../../core/services/billing-service';
import { CommerceService } from '../../../core/services/commerce-service';
import { DirhamPipe } from '../../../shared/pipes/dirham-pipe';

type AccountSection = 'tableau-de-bord' | 'commandes' | 'factures' | 'devis' | 'documents' | 'sites' | 'equipe';

@Component({
  selector: 'app-account-page',
  imports: [RouterLink, DirhamPipe],
  templateUrl: './account-page.html',
})
export class AccountPage {
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  protected readonly auth = inject(AuthService);
  protected readonly commerce = inject(CommerceService);
  protected readonly billing = inject(BillingService);

  protected readonly orderLabels = ORDER_STATUS_LABELS;
  protected readonly quoteLabels = QUOTE_STATUS_LABELS;
  protected readonly invoiceLabels = INVOICE_STATUS_LABELS;
  protected readonly Math = Math;

  protected readonly menu: { id: AccountSection; label: string; icon: string }[] = [
    { id: 'tableau-de-bord', label: 'Mon tableau de bord', icon: 'dashboard' },
    { id: 'commandes', label: 'Commandes & suivis', icon: 'inventory_2' },
    { id: 'factures', label: 'Factures & encours', icon: 'receipt_long' },
    { id: 'devis', label: 'Devis proforma & offres', icon: 'request_quote' },
    { id: 'documents', label: 'Protocoles & FDS lots', icon: 'verified_user' },
    { id: 'sites', label: 'Sites de livraison', icon: 'location_on' },
    { id: 'equipe', label: "Équipe & seuils d'achat", icon: 'badge' },
  ];

  /** Section ouverte : ?section=factures (lien de retour d'une facture) ou le tableau de bord. */
  protected readonly section = signal<AccountSection>(
    this.menu.some((entry) => entry.id === this.route.snapshot.queryParamMap.get('section'))
      ? (this.route.snapshot.queryParamMap.get('section') as AccountSection)
      : 'tableau-de-bord',
  );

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

  protected readonly sites = [
    { label: 'Site principal — laboratoire central', address: '12, rue Ibn Battouta, Maârif — Casablanca', main: true },
    { label: 'Antenne de prélèvement Ain Diab', address: '45, boulevard de la Corniche — Casablanca', main: false },
    { label: 'Plateforme technique Rabat', address: "8, avenue Mohammed V — Rabat", main: false },
  ];

  protected readonly team = [
    { name: 'Salma El Amrani', role: 'Directrice de laboratoire', threshold: 100000 },
    { name: 'Youssef Kabbaj', role: 'Responsable achats', threshold: 50000 },
    { name: 'Nawal Berrada', role: 'Technicienne référente', threshold: 5000 },
  ];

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
