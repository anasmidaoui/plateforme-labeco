import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { QUOTE_STATUS_LABELS, Quote, QuoteStatus } from '../../core/models/commerce';
import { CommerceService } from '../../core/services/commerce-service';
import { DirhamPipe } from '../../shared/pipes/dirham-pipe';
import { queryParamSignal } from '../../shared/utils/query-param';

type QuoteFilter = 'a-chiffrer' | 'envoyes' | 'acceptes' | 'expires' | 'tous';

const FILTERS: Record<QuoteFilter, QuoteStatus[] | null> = {
  'a-chiffrer': ['brouillon'],
  envoyes: ['envoyee', 'en-negociation'],
  acceptes: ['acceptee'],
  expires: ['expiree'],
  tous: null,
};

/**
 * Demandes de devis reçues de la boutique (quote-service) : chiffrage, envoi,
 * suivi jusqu'à l'acceptation. Envoyer pose la date d'émission (délai réel du
 * tableau de bord) et la validité, 30 jours par défaut.
 */
@Component({
  selector: 'app-admin-quotes-page',
  imports: [FormsModule, DirhamPipe],
  templateUrl: './admin-quotes-page.html',
})
export class AdminQuotesPage {
  protected readonly commerce = inject(CommerceService);
  protected readonly labels = QUOTE_STATUS_LABELS;

  protected readonly tabs: { id: QuoteFilter; label: string }[] = [
    { id: 'a-chiffrer', label: 'À chiffrer' },
    { id: 'envoyes', label: 'Envoyés' },
    { id: 'acceptes', label: 'Acceptés' },
    { id: 'expires', label: 'Expirés' },
    { id: 'tous', label: 'Tous' },
  ];

  protected readonly filter = signal<QuoteFilter>('a-chiffrer');
  /** Filtre texte porté par l'URL (?q=), comme les commandes. */
  private readonly queryParam = queryParamSignal('q');
  protected readonly query = this.queryParam.value;
  protected readonly opened = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly message = signal<{ kind: 'ok' | 'error'; text: string } | null>(null);

  /** Chiffrage en cours de saisie pour le devis ouvert. */
  protected readonly amount = signal<number | null>(null);
  protected readonly discount = signal<number | null>(0);
  protected readonly validUntil = signal('');

  protected readonly counts = computed(() => {
    const quotes = this.commerce.quotes();
    return Object.fromEntries(
      this.tabs.map((tab) => [tab.id, quotes.filter((quote) => matches(quote, tab.id)).length]),
    ) as Record<QuoteFilter, number>;
  });

  protected readonly filtered = computed(() => {
    const needle = this.query().toLowerCase().trim();
    return this.commerce.quotes().filter(
      (quote) =>
        matches(quote, this.filter()) &&
        (!needle ||
          [quote.reference, quote.customerCompany, quote.contactName ?? '', quote.email ?? '', quote.deliveryCity ?? '']
            .join(' ')
            .toLowerCase()
            .includes(needle)),
    );
  });

  /** Montant net affiché avant l'envoi : remise déduite. */
  protected readonly netAmount = computed(() => {
    const amount = this.amount() ?? 0;
    const discount = this.discount() ?? 0;
    return Math.round(amount * (1 - discount / 100) * 100) / 100;
  });

  constructor() {
    this.commerce.reloadQuotes();
  }

  protected setQuery(value: string): void {
    this.queryParam.set(value);
  }

  protected toggle(quote: Quote): void {
    if (this.opened() === quote.id) {
      this.opened.set(null);
      return;
    }
    this.opened.set(quote.id);
    this.message.set(null);
    this.amount.set(quote.subtotalHt && quote.subtotalHt > 0 ? quote.subtotalHt : null);
    this.discount.set(quote.negotiatedDiscount ?? 0);
    this.validUntil.set(quote.validUntil ?? '');
  }

  /** Envoyer ou renvoyer le devis chiffré. */
  protected send(quote: Quote): void {
    const amount = this.amount();
    if (amount === null || !(amount > 0)) {
      this.message.set({ kind: 'error', text: 'Indiquez le montant HT du devis avant de l’envoyer.' });
      return;
    }
    this.apply(quote, 'envoyee', true);
  }

  protected setStatus(quote: Quote, status: QuoteStatus): void {
    this.apply(quote, status, false);
  }

  private apply(quote: Quote, status: QuoteStatus, withPricing: boolean): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.message.set(null);
    this.commerce
      .updateQuote(quote.id, {
        status,
        ...(withPricing
          ? {
              amountHt: this.amount() ?? 0,
              discountPct: this.discount() ?? 0,
              ...(this.validUntil() ? { validUntil: this.validUntil() } : {}),
            }
          : {}),
      })
      .subscribe({
        next: (updated) => {
          this.busy.set(false);
          this.message.set({
            kind: 'ok',
            text:
              status === 'envoyee'
                ? `Devis ${updated.reference} envoyé : ${updated.totalHt.toLocaleString('fr-FR')} DH HT, valable jusqu'au ${updated.validUntil}. Transmettez-le à ${updated.email}.`
                : `Devis ${updated.reference} : ${this.labels[updated.status]}.`,
          });
        },
        error: (error: Error) => {
          this.busy.set(false);
          this.message.set({ kind: 'error', text: error.message });
        },
      });
  }

  /** Écrire au demandeur, objet pré-rempli avec la référence. */
  protected mailto(quote: Quote): string {
    const subject = encodeURIComponent(`Votre devis ${quote.reference} — LabEco Maroc`);
    return `mailto:${quote.email}?subject=${subject}`;
  }

  protected palette(status: QuoteStatus): string {
    switch (status) {
      case 'brouillon':
        return 'bg-amber-500/15 text-amber-800';
      case 'acceptee':
        return 'bg-emerald-500/10 text-emerald-700';
      case 'expiree':
        return 'bg-red-500/10 text-red-700';
      default:
        return 'bg-secondary-container text-on-secondary-container';
    }
  }
}

function matches(quote: Quote, filter: QuoteFilter): boolean {
  const statuses = FILTERS[filter];
  return statuses === null || statuses.includes(quote.status);
}
