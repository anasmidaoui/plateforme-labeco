import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { INVOICE_STATUS_LABELS, Invoice, InvoiceStatus } from '../../core/models/billing';
import { PAYMENT_LABELS } from '../../core/models/commerce';
import { BillingService } from '../../core/services/billing-service';
import { DirhamPipe } from '../../shared/pipes/dirham-pipe';
import { queryParamSignal } from '../../shared/utils/query-param';

type InvoiceFilter = 'toutes' | 'a-encaisser' | 'en-retard' | 'payee' | 'annulee';

/** Action en cours de saisie sur une ligne : encaissement (référence) ou annulation (motif). */
interface PendingAction {
  invoiceId: string;
  kind: 'payer' | 'annuler';
  note: string;
}

@Component({
  selector: 'app-admin-invoices-page',
  imports: [FormsModule, RouterLink, DirhamPipe],
  templateUrl: './admin-invoices-page.html',
})
export class AdminInvoicesPage {
  protected readonly billing = inject(BillingService);

  protected readonly statusLabels = INVOICE_STATUS_LABELS;
  protected readonly paymentLabels = PAYMENT_LABELS;

  protected readonly filter = signal<InvoiceFilter>('toutes');
  private readonly queryParam = queryParamSignal('q');
  protected readonly query = this.queryParam.value;

  protected readonly pending = signal<PendingAction | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly tabs = computed(() => {
    const invoices = this.billing.invoices();
    const count = (...statuses: InvoiceStatus[]) =>
      invoices.filter((invoice) => statuses.includes(invoice.status)).length;
    return [
      { id: 'toutes' as InvoiceFilter, label: 'Toutes', count: invoices.length },
      {
        id: 'a-encaisser' as InvoiceFilter,
        label: 'À encaisser',
        count: count('emise', 'en-retard'),
      },
      { id: 'en-retard' as InvoiceFilter, label: 'En retard', count: count('en-retard') },
      { id: 'payee' as InvoiceFilter, label: 'Réglées', count: count('payee') },
      { id: 'annulee' as InvoiceFilter, label: 'Annulées', count: count('annulee') },
    ];
  });

  protected readonly filtered = computed(() => {
    const needle = this.query().toLowerCase().trim();
    return this.billing.invoices().filter((invoice) => {
      switch (this.filter()) {
        case 'a-encaisser':
          if (invoice.status !== 'emise' && invoice.status !== 'en-retard') {
            return false;
          }
          break;
        case 'toutes':
          break;
        default:
          if (invoice.status !== this.filter()) {
            return false;
          }
      }
      return (
        !needle ||
        invoice.number.toLowerCase().includes(needle) ||
        invoice.orderReference.toLowerCase().includes(needle) ||
        invoice.customerCompany.toLowerCase().includes(needle)
      );
    });
  });

  protected setQuery(value: string): void {
    this.queryParam.set(value);
  }

  protected start(invoice: Invoice, kind: PendingAction['kind']): void {
    this.error.set(null);
    this.pending.set({ invoiceId: invoice.id, kind, note: '' });
  }

  protected setNote(note: string): void {
    this.pending.update((action) => (action ? { ...action, note } : action));
  }

  protected confirm(invoice: Invoice): void {
    const action = this.pending();
    if (!action || this.busy()) {
      return;
    }
    if (action.kind === 'annuler' && !action.note.trim()) {
      this.error.set("Indiquez le motif de l'annulation.");
      return;
    }
    this.busy.set(true);
    const request =
      action.kind === 'payer'
        ? this.billing.markPaid(invoice.id, action.note.trim())
        : this.billing.cancel(invoice.id, action.note.trim());
    request.subscribe({
      next: () => {
        this.busy.set(false);
        this.pending.set(null);
      },
      error: (error: Error) => {
        this.busy.set(false);
        this.error.set(`${invoice.number} : ${error.message}`);
      },
    });
  }

  protected palette(status: InvoiceStatus): string {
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
}
