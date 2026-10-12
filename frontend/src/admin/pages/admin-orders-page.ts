import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { INVOICEABLE_ORDER_STATUSES } from '../../core/models/billing';
import {
  ORDER_STATUS_LABELS,
  Order,
  OrderStatus,
  PAYMENT_LABELS,
} from '../../core/models/commerce';
import { BillingService } from '../../core/services/billing-service';
import { CommerceService } from '../../core/services/commerce-service';
import { DirhamPipe } from '../../shared/pipes/dirham-pipe';
import { queryParamSignal } from '../../shared/utils/query-param';

type StatusFilter = OrderStatus | 'toutes';

@Component({
  selector: 'app-admin-orders-page',
  imports: [FormsModule, RouterLink, DirhamPipe],
  templateUrl: './admin-orders-page.html',
})
export class AdminOrdersPage {
  protected readonly commerce = inject(CommerceService);
  protected readonly billing = inject(BillingService);

  protected readonly orderLabels = ORDER_STATUS_LABELS;
  protected readonly paymentLabels = PAYMENT_LABELS;
  protected readonly statuses: OrderStatus[] = [
    'en-attente',
    'validee',
    'en-preparation',
    'expediee',
    'livree',
    'annulee',
  ];

  protected readonly filter = signal<StatusFilter>('toutes');
  /** Filtre texte, porté par l'URL (?q=) : la barre de la console peut le poser. */
  private readonly queryParam = queryParamSignal('q');
  protected readonly query = this.queryParam.value;
  protected readonly expanded = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  /** Commandes dont la facture est en cours d'émission : un double clic n'en émet pas deux. */
  protected readonly invoicing = signal<ReadonlySet<string>>(new Set());

  protected readonly tabs = computed(() => {
    const orders = this.commerce.orders();
    const count = (status: OrderStatus) => orders.filter((order) => order.status === status).length;
    return [
      { id: 'toutes' as StatusFilter, label: 'Toutes', count: orders.length },
      { id: 'en-preparation' as StatusFilter, label: 'À préparer', count: count('en-preparation') + count('validee') },
      { id: 'expediee' as StatusFilter, label: 'En transit', count: count('expediee') },
      { id: 'en-attente' as StatusFilter, label: 'Bon administratif', count: count('en-attente') },
      { id: 'livree' as StatusFilter, label: 'Livrées', count: count('livree') },
    ];
  });

  protected readonly filtered = computed(() => {
    const needle = this.query().toLowerCase().trim();
    return this.commerce.orders().filter((order) => {
      if (this.filter() === 'en-preparation') {
        if (!['en-preparation', 'validee'].includes(order.status)) {
          return false;
        }
      } else if (this.filter() !== 'toutes' && order.status !== this.filter()) {
        return false;
      }
      if (!needle) {
        return true;
      }
      return (
        order.reference.toLowerCase().includes(needle) ||
        order.customerCompany.toLowerCase().includes(needle) ||
        order.customerName.toLowerCase().includes(needle) ||
        order.lines.some((line) => line.ref.toLowerCase().includes(needle))
      );
    });
  });

  protected readonly totals = computed(() => ({
    ht: this.filtered().reduce((total, order) => total + order.totalHt, 0),
    count: this.filtered().length,
  }));

  protected setQuery(value: string): void {
    this.queryParam.set(value);
  }

  protected toggle(orderId: string): void {
    this.expanded.update((current) => (current === orderId ? null : orderId));
  }

  protected advance(order: Order): void {
    const flow: OrderStatus[] = ['en-attente', 'validee', 'en-preparation', 'expediee', 'livree'];
    const index = flow.indexOf(order.status);
    if (index === -1 || index === flow.length - 1) {
      return;
    }
    this.changeStatus(order, flow[index + 1]);
  }

  /** Facturable à l'expédition, et pas déjà facturée. */
  protected canInvoice(order: Order): boolean {
    return (
      (INVOICEABLE_ORDER_STATUSES as readonly string[]).includes(order.status) &&
      !this.billing.byOrder().has(order.id)
    );
  }

  protected issueInvoice(order: Order): void {
    if (this.invoicing().has(order.id)) {
      return;
    }
    this.actionError.set(null);
    this.invoicing.update((ids) => new Set(ids).add(order.id));
    const done = () =>
      this.invoicing.update((ids) => {
        const next = new Set(ids);
        next.delete(order.id);
        return next;
      });
    this.billing.issue(order.id).subscribe({
      next: done,
      error: (error: Error) => {
        done();
        this.actionError.set(`${order.reference} : ${error.message}`);
      },
    });
  }

  protected cancel(order: Order): void {
    this.changeStatus(order, 'annulee');
  }

  private changeStatus(order: Order, status: OrderStatus): void {
    this.actionError.set(null);
    this.commerce.updateOrderStatus(order.id, status).subscribe({
      error: (error: HttpErrorResponse) =>
        this.actionError.set(
          `${order.reference} : ${error.error?.detail ?? 'le service commandes ne répond pas.'}`,
        ),
    });
  }

  protected palette(status: OrderStatus): string {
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
}
