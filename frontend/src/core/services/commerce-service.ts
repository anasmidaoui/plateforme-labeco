import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { Observable, catchError, tap, throwError } from 'rxjs';

import { CommerceApi } from '../api/commerce-api';
import {
  CheckoutPayload,
  Order,
  OrderLine,
  OrderStatus,
  Quote,
  QuoteRequest,
} from '../models/commerce';
import { AuthService } from './auth-service';

@Injectable({ providedIn: 'root' })
export class CommerceService {
  private readonly api = inject(CommerceApi);
  private readonly auth = inject(AuthService);

  private readonly ordersSignal = signal<Order[]>([]);
  private readonly quotesSignal = signal<Quote[]>([]);

  readonly orders = this.ordersSignal.asReadonly();
  readonly quotes = this.quotesSignal.asReadonly();

  /**
   * Commandes du client connecté, pour l'espace client B2B. Le tri est fait
   * par order-service, d'après le jeton : un client ne reçoit que celles de
   * son laboratoire. Filtrer ici, sur le nom de société, n'aurait rien protégé.
   */
  readonly myOrders = computed(() => (this.auth.user()?.role === 'client' ? this.ordersSignal() : []));

  readonly myQuotes = computed(() => {
    const company = this.auth.user()?.company;
    return company
      ? this.quotesSignal().filter((quote) => quote.customerCompany === company)
      : [];
  });

  /** Indicateurs du tableau de bord administrateur. */
  readonly stats = computed(() => {
    const orders = this.ordersSignal();
    const active = orders.filter(
      (order) => !['livree', 'annulee'].includes(order.status),
    );
    const revenue = orders
      .filter((order) => order.status !== 'annulee')
      .reduce((total, order) => total + order.totalHt, 0);
    return {
      revenueHt: Math.round(revenue),
      activeOrders: active.length,
      totalOrders: orders.length,
      pendingQuotes: this.quotesSignal().filter((quote) =>
        ['envoyee', 'en-negociation', 'brouillon'].includes(quote.status),
      ).length,
      deliveredOrders: orders.filter((order) => order.status === 'livree').length,
      toPrepare: orders.filter((order) => ['validee', 'en-preparation'].includes(order.status)).length,
      inTransit: orders.filter((order) => order.status === 'expediee').length,
      awaitingApproval: orders.filter((order) => order.status === 'en-attente').length,
    };
  });

  constructor() {
    // Les commandes ne se lisent que connecté (401 sinon), et dépendent du
    // compte : rechargées à chaque connexion, vidées à la déconnexion.
    effect(() => {
      const user = this.auth.user();
      untracked(() => (user ? this.reloadOrders() : this.ordersSignal.set([])));
    });
    this.api.getQuotes().subscribe((quotes) => this.quotesSignal.set(quotes));
  }

  reloadOrders(): void {
    this.api.getOrders().subscribe((orders) => this.ordersSignal.set(orders));
  }

  orderByReference(reference: string): Order | undefined {
    return this.ordersSignal().find((order) => order.reference === reference);
  }

  /**
   * Enregistre une commande. Le panier n'est pas connu d'ici : la page de
   * commande transmet ses lignes et le vide ensuite. La console, qui lit ce
   * service sans jamais commander, n'embarque ainsi pas le code du panier.
   */
  placeOrder(payload: CheckoutPayload, lines: OrderLine[], totalHt: number): Observable<Order> {
    return this.api
      .submitOrder(payload, lines, totalHt)
      .pipe(tap((order) => this.ordersSignal.update((orders) => [order, ...orders])));
  }

  submitQuoteRequest(request: QuoteRequest): Observable<Quote> {
    return this.api
      .submitQuoteRequest(request)
      .pipe(tap((quote) => this.quotesSignal.update((quotes) => [quote, ...quotes])));
  }

  updateOrderStatus(orderId: string, status: OrderStatus): Observable<Order> {
    return this.api.updateOrderStatus(orderId, status).pipe(
      tap((updated) =>
        this.ordersSignal.update((orders) =>
          orders.map((order) => (order.id === updated.id ? { ...updated } : order)),
        ),
      ),
      // Refus du serveur (transition interdite, modification concurrente) :
      // la liste locale n'est plus fiable, on la recharge.
      catchError((error) => {
        this.reloadOrders();
        return throwError(() => error);
      }),
    );
  }
}
