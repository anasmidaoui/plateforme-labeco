import { PaymentMethod } from './commerce';

/** « En retard » : émise, échéance dépassée. Calculé par billing-service, jamais saisi. */
export type InvoiceStatus = 'emise' | 'en-retard' | 'payee' | 'annulee';

export interface InvoiceLine {
  ref: string;
  name: string;
  quantity: number;
  unitPriceHt: number;
  /** Taux de TVA, ex. 0.2. */
  taxRate: number;
  lineTotalHt: number;
}

/** Facture, recopiée de la commande à l'émission et figée ensuite. */
export interface Invoice {
  id: string;
  /** Numéro continu dans l'année, ex. « FAC-2026-00012 ». */
  number: string;
  orderId: string;
  orderReference: string;
  status: InvoiceStatus;
  issuedAt: string;
  dueAt?: string;
  paidAt?: string;
  paymentMethod: PaymentMethod;
  paymentReference?: string;
  purchaseOrderNumber?: string;
  customerCompany: string;
  customerIce?: string;
  billingAddress: string;
  billingCity: string;
  subtotalHt: number;
  volumeDiscount: number;
  shippingHt: number;
  totalHt: number;
  vatAmount: number;
  totalTtc: number;
  cancelReason?: string;
  lines: InvoiceLine[];
}

/** Encours : factures émises non réglées. */
export interface Outstanding {
  outstandingTtc: number;
  overdueTtc: number;
  openInvoices: number;
  overdueInvoices: number;
}

export const INVOICE_STATUS_LABELS: Record<InvoiceStatus, string> = {
  emise: 'À régler',
  'en-retard': 'En retard',
  payee: 'Réglée',
  annulee: 'Annulée',
};

/** Une commande se facture à l'expédition (règle de billing-service). */
export const INVOICEABLE_ORDER_STATUSES = ['expediee', 'livree'] as const;
