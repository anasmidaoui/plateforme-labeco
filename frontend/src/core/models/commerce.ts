import { Product } from './catalog';

export interface CartLine {
  product: Product;
  quantity: number;
  /** Prix unitaire HT retenu, dégressif selon la quantité. */
  unitPrice: number;
}

export interface CartTotals {
  itemCount: number;
  subtotalHt: number;
  /** Remise dégressive obtenue par rapport au prix unitaire de base. */
  volumeDiscount: number;
  shipping: number;
  vat: number;
  totalTtc: number;
}

export type OrderStatus =
  | 'en-attente'
  | 'validee'
  | 'en-preparation'
  | 'expediee'
  | 'livree'
  | 'annulee';

export type PaymentMethod = 'virement' | 'bon-de-commande' | 'carte' | 'compte-30j';

export interface OrderLine {
  ref: string;
  name: string;
  quantity: number;
  unitPrice: number;
  /** Numéro de lot analytique, affiché en monospace. */
  lot?: string;
}

export interface Order {
  id: string;
  /** Numéro de commande, ex. « CMD-2026-0431 ». */
  reference: string;
  date: string;
  customerName: string;
  customerCompany: string;
  status: OrderStatus;
  lines: OrderLine[];
  totalHt: number;
  totalTtc: number;
  paymentMethod: PaymentMethod;
  deliveryAddress: string;
  /** Numéro de suivi transporteur, présent dès l'expédition. */
  tracking?: string;
  expectedDelivery?: string;
}

export type QuoteStatus = 'brouillon' | 'envoyee' | 'en-negociation' | 'acceptee' | 'expiree';

export interface Quote {
  id: string;
  reference: string;
  date: string;
  validUntil: string;
  status: QuoteStatus;
  customerCompany: string;
  lines: OrderLine[];
  totalHt: number;
  /** Remise négociée en pourcentage sur le total HT. */
  negotiatedDiscount: number;
}

/** Charge utile du formulaire « Demande de devis B2B ». */
export interface QuoteRequest {
  company: string;
  ice: string;
  contactName: string;
  email: string;
  phone: string;
  laboratoryType: string;
  deliveryCity: string;
  deadline: string;
  budget: string;
  comment: string;
  needsTechnicalVisit: boolean;
  lines: { ref: string; label: string; quantity: number }[];
}

/** Charge utile du tunnel de commande. */
export interface CheckoutPayload {
  deliveryContact: string;
  deliveryAddress: string;
  deliveryCity: string;
  deliveryPostalCode: string;
  deliveryPhone: string;
  billingSameAsDelivery: boolean;
  billingAddress: string;
  purchaseOrderNumber: string;
  paymentMethod: PaymentMethod;
  deliveryNotes: string;
  acceptsTerms: boolean;
}

export const ORDER_STATUS_LABELS: Record<OrderStatus, string> = {
  'en-attente': 'En attente de validation',
  validee: 'Validée',
  'en-preparation': 'En préparation',
  expediee: 'Expédiée',
  livree: 'Livrée',
  annulee: 'Annulée',
};

export const QUOTE_STATUS_LABELS: Record<QuoteStatus, string> = {
  brouillon: 'Brouillon',
  envoyee: 'Envoyée',
  'en-negociation': 'En négociation',
  acceptee: 'Acceptée',
  expiree: 'Expirée',
};

export const PAYMENT_LABELS: Record<PaymentMethod, string> = {
  virement: 'Virement bancaire',
  'bon-de-commande': 'Bon de commande administratif',
  carte: 'Carte bancaire (CMI)',
  'compte-30j': 'Compte B2B — paiement 30 jours',
};
