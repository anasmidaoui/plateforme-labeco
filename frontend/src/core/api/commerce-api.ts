import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, of } from 'rxjs';

import { ORDERS, QUOTES } from '../data/operations';
import {
  CheckoutPayload,
  Order,
  OrderLine,
  Quote,
  QuoteRequest,
} from '../models/commerce';
import { AuthService } from '../services/auth-service';

/** Frontière avec le backend commandes / devis. */
export abstract class CommerceApi {
  abstract getOrders(): Observable<Order[]>;
  abstract getQuotes(): Observable<Quote[]>;
  abstract submitOrder(payload: CheckoutPayload, lines: OrderLine[], totalHt: number): Observable<Order>;
  abstract submitQuoteRequest(request: QuoteRequest): Observable<Quote>;
  abstract updateOrderStatus(orderId: string, status: Order['status']): Observable<Order>;
}

let sequence = 432;
const nextReference = (prefix: string) => `${prefix}-2026-${String(++sequence).padStart(4, '0')}`;

@Injectable()
export class MockCommerceApi extends CommerceApi {
  private readonly auth = inject(AuthService);
  private readonly orders = [...ORDERS];
  private readonly quotes = [...QUOTES];

  /** Même règle qu'order-service : l'administration voit tout, un client son laboratoire. */
  getOrders(): Observable<Order[]> {
    const user = this.auth.user();
    const visible =
      user?.role === 'admin'
        ? this.orders
        : this.orders.filter((order) => !!user && order.customerCompany === user.company);
    return of([...visible]);
  }

  getQuotes(): Observable<Quote[]> {
    return of([...this.quotes]);
  }

  submitOrder(payload: CheckoutPayload, lines: OrderLine[], totalHt: number): Observable<Order> {
    const order: Order = {
      id: `o${Date.now()}`,
      reference: nextReference('CMD'),
      date: new Date().toISOString().slice(0, 10),
      customerName: payload.deliveryContact,
      customerCompany: payload.deliveryContact,
      status: 'en-attente',
      lines,
      totalHt,
      totalTtc: Math.round(totalHt * 1.2 * 100) / 100,
      paymentMethod: payload.paymentMethod,
      deliveryAddress: `${payload.deliveryAddress}, ${payload.deliveryPostalCode} ${payload.deliveryCity}`,
    };
    this.orders.unshift(order);
    return of(order);
  }

  submitQuoteRequest(request: QuoteRequest): Observable<Quote> {
    const lines: OrderLine[] = request.lines.map((line) => ({
      ref: line.ref,
      name: line.label,
      quantity: line.quantity,
      unitPrice: 0,
    }));
    const quote: Quote = {
      id: `q${Date.now()}`,
      reference: nextReference('DEV'),
      date: new Date().toISOString().slice(0, 10),
      validUntil: new Date(Date.now() + 30 * 86_400_000).toISOString().slice(0, 10),
      status: 'envoyee',
      customerCompany: request.company,
      lines,
      totalHt: 0,
      negotiatedDiscount: 0,
    };
    this.quotes.unshift(quote);
    return of(quote);
  }

  updateOrderStatus(orderId: string, status: Order['status']): Observable<Order> {
    const order = this.orders.find((candidate) => candidate.id === orderId);
    if (!order) {
      throw new Error(`Commande introuvable : ${orderId}`);
    }
    order.status = status;
    return of(order);
  }
}

/**
 * Commandes servies par order-service. Les devis restent simulés tant que
 * quote-service n'expose pas d'API.
 */
@Injectable()
export class HttpCommerceApi extends CommerceApi {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly quotesMock = new MockCommerceApi();

  /** Relayé vers order-service par le proxy de dev et par nginx. */
  private readonly base = '/api/orders';

  getOrders(): Observable<Order[]> {
    return this.http.get<Order[]>(this.base);
  }

  getQuotes(): Observable<Quote[]> {
    return this.quotesMock.getQuotes();
  }

  /** Le serveur recalcule les totaux : `totalHt` n'est pas transmis. */
  submitOrder(payload: CheckoutPayload, lines: OrderLine[], _totalHt: number): Observable<Order> {
    const user = this.auth.user();
    const billingAddress = payload.billingSameAsDelivery
      ? payload.deliveryAddress
      : payload.billingAddress || payload.deliveryAddress;
    return this.http.post<Order>(this.base, {
      deliveryContact: payload.deliveryContact,
      deliveryPhone: payload.deliveryPhone,
      deliveryAddress: payload.deliveryAddress,
      deliveryCity: payload.deliveryCity,
      deliveryPostalCode: payload.deliveryPostalCode,
      deliveryNotes: payload.deliveryNotes,
      purchaseOrderNumber: payload.purchaseOrderNumber,
      paymentMethod: payload.paymentMethod,
      billingCompany: user?.company || payload.deliveryContact,
      billingIce: user?.ice,
      billingAddress,
      billingCity: payload.deliveryCity,
      lines: lines.map(({ ref, name, quantity, unitPrice }) => ({ ref, name, quantity, unitPrice })),
    });
  }

  submitQuoteRequest(request: QuoteRequest): Observable<Quote> {
    return this.quotesMock.submitQuoteRequest(request);
  }

  updateOrderStatus(orderId: string, status: Order['status']): Observable<Order> {
    return this.http.patch<Order>(`${this.base}/${encodeURIComponent(orderId)}/status`, { status });
  }
}
