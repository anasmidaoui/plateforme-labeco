import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError } from 'rxjs';

import { toUserErrorWith } from '../../core/api/auth-api';

const toUserError = toUserErrorWith("L'historique n'a pas pu être chargé : le service ne répond pas.");

/** Un champ modifié : valeurs lisibles, null quand il était (ou devient) vide. */
export interface FieldChange {
  field: string;
  before: string | null;
  after: string | null;
}

// --- Fiche produit (catalog-service) ------------------------------------------------

export interface ProductEvent {
  id: number;
  action: 'created' | 'updated' | 'archived' | 'restored';
  /** E-mail du compte qui a agi. */
  actor: string | null;
  changes: FieldChange[];
  at: string;
}

export interface ProductHistory {
  slug: string;
  name: string;
  active: boolean;
  createdAt: string;
  updatedAt: string;
  /** Le plus récent d'abord. */
  events: ProductEvent[];
}

// --- Commande (order-service) -------------------------------------------------------

export interface OrderStatusEvent {
  /** null pour la commande passée en ligne. */
  from: string | null;
  fromLabel: string | null;
  to: string;
  toLabel: string;
  actor: string | null;
  note: string | null;
  at: string;
}

export interface OrderFileLine {
  ref: string;
  name: string;
  packaging: string | null;
  variantId: number | null;
  quantity: number;
  unitPriceHt: number;
  lineTotalHt: number;
  lot: string | null;
}

/** Dossier complet d'une commande, tel qu'enregistré. */
export interface OrderFile {
  id: number;
  reference: string;
  status: string;
  statusLabel: string;
  placedAt: string;
  paymentMethod: string;
  purchaseOrderNumber: string | null;
  deliveryContact: string;
  deliveryPhone: string | null;
  deliveryAddress: string;
  deliveryCity: string;
  deliveryPostalCode: string | null;
  deliveryNotes: string | null;
  billingCompany: string;
  billingIce: string | null;
  billingAddress: string;
  billingCity: string;
  subtotalHt: number;
  volumeDiscountHt: number;
  shippingHt: number;
  totalHt: number;
  vatAmount: number;
  totalTtc: number;
  carrier: string | null;
  trackingNumber: string | null;
  expectedDeliveryAt: string | null;
  shippedAt: string | null;
  deliveredAt: string | null;
  lines: OrderFileLine[];
}

export interface OrderHistory {
  order: OrderFile;
  /** De la plus ancienne étape à la plus récente. */
  events: OrderStatusEvent[];
}

// --- Stock (inventory-service) ------------------------------------------------------

/**
 * adjustment : saisie d'un dépôt dans la console ; average_delay : délai moyen
 * du produit ; reserved, shipped, released : mouvements dus aux commandes.
 */
export type StockEventKind = 'adjustment' | 'average_delay' | 'reserved' | 'shipped' | 'released';

export interface StockEvent {
  kind: StockEventKind;
  at: string;
  actor: string | null;
  variantId: number | null;
  /** Nom du dépôt. */
  warehouse: string | null;
  changes: FieldChange[];
  orderId: number | null;
  quantity: number | null;
}

/**
 * Historiques de la console : chaque service raconte ce qu'il possède, la page
 * Historique les assemble. Implémentation HTTP par défaut, comme ContactApi.
 */
@Injectable({ providedIn: 'root', useFactory: () => inject(HttpAdminHistoryApi) })
export abstract class AdminHistoryApi {
  abstract product(slug: string): Observable<ProductHistory>;
  abstract order(orderId: string): Observable<OrderHistory>;
  abstract stock(variantId: string): Observable<StockEvent[]>;
  /** Ce qu'une commande a fait au stock : réservé, expédié, rendu. */
  abstract orderStock(orderId: string): Observable<StockEvent[]>;
}

@Injectable({ providedIn: 'root' })
export class HttpAdminHistoryApi extends AdminHistoryApi {
  private readonly http = inject(HttpClient);

  product(slug: string): Observable<ProductHistory> {
    return this.http
      .get<ProductHistory>(`/api/catalog/admin/products/${encodeURIComponent(slug)}/history`)
      .pipe(catchError(toUserError));
  }

  order(orderId: string): Observable<OrderHistory> {
    return this.http
      .get<OrderHistory>(`/api/orders/${encodeURIComponent(orderId)}/history`)
      .pipe(catchError(toUserError));
  }

  stock(variantId: string): Observable<StockEvent[]> {
    return this.http
      .get<StockEvent[]>(`/api/inventory/admin/history/${encodeURIComponent(variantId)}`)
      .pipe(catchError(toUserError));
  }

  orderStock(orderId: string): Observable<StockEvent[]> {
    return this.http
      .get<StockEvent[]>('/api/inventory/admin/history', { params: { orderId } })
      .pipe(catchError(toUserError));
  }
}
