import { Invoice } from '../../core/models/billing';
import { PriceHistoryEntry } from '../api/admin-catalog-api';
import {
  FieldChange,
  OrderFile,
  OrderHistory,
  ProductHistory,
  StockEvent,
} from '../api/admin-history-api';

/**
 * Chronologies de la page Historique : les données brutes des services,
 * mises en mots pour l'administration. Fonctions pures, sans Angular.
 */

export type Tone = 'primary' | 'success' | 'info' | 'warning' | 'danger' | 'neutral';

export interface TimelineEntry {
  key: string;
  /** Instant ISO (ou date AAAA-MM-JJ), pour le tri. */
  at: string;
  /** « 10/11/2026 à 09:45 ». */
  when: string;
  icon: string;
  tone: Tone;
  title: string;
  /** E-mail du compte qui a agi ; null pour une étape automatique. */
  actor: string | null;
  details: string[];
  changes: FieldChange[];
  /** Mouvement de stock dû à une commande : lien vers son historique. */
  orderId?: number | null;
}

interface Step {
  icon: string;
  tone: Tone;
  title: string;
}

const DATE_TIME = new Intl.DateTimeFormat('fr-FR', { dateStyle: 'short', timeStyle: 'short' });
const MONEY = new Intl.NumberFormat('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

/** « 10/11/2026 à 09:45 », ou « 10/11/2026 » pour une date seule. */
export function formatWhen(value: string | null | undefined): string {
  if (!value) {
    return '';
  }
  if (/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    return value.split('-').reverse().join('/');
  }
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : DATE_TIME.format(date).replace(' ', ' à ');
}

export function money(value: number | null | undefined): string {
  return MONEY.format(value ?? 0);
}

const time = (value: string): number => {
  const parsed = new Date(value).getTime();
  return Number.isNaN(parsed) ? 0 : parsed;
};

const oldestFirst = (entries: TimelineEntry[]) => [...entries].sort((a, b) => time(a.at) - time(b.at));
const newestFirst = (entries: TimelineEntry[]) => [...entries].sort((a, b) => time(b.at) - time(a.at));

function entry(key: string, at: string, step: Step, extra: Partial<TimelineEntry> = {}): TimelineEntry {
  return {
    key,
    at,
    when: formatWhen(at),
    icon: step.icon,
    tone: step.tone,
    title: step.title,
    actor: null,
    details: [],
    changes: [],
    ...extra,
  };
}

const present = (lines: (string | null | undefined | false)[]): string[] =>
  lines.filter((line): line is string => !!line);

// --- Commande ------------------------------------------------------------------------

const ORDER_STEPS: Record<string, Step> = {
  'en-attente': { icon: 'shopping_cart', tone: 'primary', title: 'Commande passée en ligne' },
  validee: { icon: 'task_alt', tone: 'success', title: 'Commande validée' },
  'en-preparation': { icon: 'inventory_2', tone: 'info', title: 'Mise en préparation' },
  expediee: { icon: 'local_shipping', tone: 'info', title: 'Commande expédiée' },
  livree: { icon: 'check_circle', tone: 'success', title: 'Commande livrée' },
  annulee: { icon: 'cancel', tone: 'danger', title: 'Commande annulée' },
};

const STOCK_STEPS: Record<string, Step> = {
  adjustment: { icon: 'tune', tone: 'info', title: 'Saisie du stock' },
  average_delay: { icon: 'schedule', tone: 'info', title: 'Délai moyen modifié' },
  reserved: { icon: 'lock', tone: 'neutral', title: 'Stock réservé' },
  shipped: { icon: 'logout', tone: 'warning', title: 'Sorti du stock' },
  released: { icon: 'undo', tone: 'success', title: 'Réservation rendue' },
};

const INVOICE_ISSUED: Step = { icon: 'receipt_long', tone: 'primary', title: 'Facture émise' };
const INVOICE_PAID: Step = { icon: 'payments', tone: 'success', title: 'Facture réglée' };

/** La procédure d'achat, dans l'ordre : étapes, stock, facture. */
export function orderTimeline(history: OrderHistory, stock: StockEvent[], invoices: Invoice[]): TimelineEntry[] {
  const order = history.order;
  const entries: TimelineEntry[] = history.events.map((event, i) => {
    const step = ORDER_STEPS[event.to] ?? { icon: 'sync', tone: 'neutral' as Tone, title: event.toLabel };
    return entry(`statut-${i}`, event.at, step, {
      actor: event.actor,
      details: present([
        event.from ? `${event.fromLabel} → ${event.toLabel}` : null,
        event.note && event.from ? `Note : ${event.note}` : null,
        ...(event.to === 'expediee' ? shipping(order) : []),
      ]),
    });
  });

  const refOf = (variantId: number | null) =>
    order.lines.find((line) => line.variantId === variantId)?.ref ?? (variantId ? `réf. n° ${variantId}` : 'référence');
  stock.forEach((event, i) => {
    const step = STOCK_STEPS[event.kind];
    if (!step) {
      return;
    }
    const verb = { reserved: 'réservé', shipped: 'sorti du stock', released: 'rendu au stock' }[
      event.kind as 'reserved' | 'shipped' | 'released'
    ];
    entries.push(
      entry(`stock-${i}`, event.at, step, {
        title: `${step.title} : ${event.quantity ?? 0} × ${refOf(event.variantId)}`,
        details: present([event.warehouse ? `Dépôt : ${event.warehouse}` : null, verb ? `Quantité ${verb}.` : null]),
      }),
    );
  });

  invoices.forEach((invoice) => {
    entries.push(
      entry(`facture-${invoice.id}`, invoice.issuedAt, INVOICE_ISSUED, {
        title: `Facture ${invoice.number} émise`,
        details: present([
          `Montant : ${money(invoice.totalTtc)} DH TTC`,
          invoice.dueAt ? `Échéance : ${formatWhen(invoice.dueAt)}` : null,
          invoice.status === 'annulee'
            ? `Facture annulée${invoice.cancelReason ? ` : ${invoice.cancelReason}` : ''}`
            : null,
        ]),
      }),
    );
    if (invoice.paidAt) {
      entries.push(
        entry(`paiement-${invoice.id}`, invoice.paidAt, INVOICE_PAID, {
          title: `Facture ${invoice.number} réglée`,
          details: present([
            invoice.paymentReference ? `Référence du paiement : ${invoice.paymentReference}` : null,
          ]),
        }),
      );
    }
  });
  return oldestFirst(entries);
}

function shipping(order: OrderFile): string[] {
  return present([
    order.carrier ? `Transporteur : ${order.carrier}` : null,
    order.trackingNumber ? `Suivi : ${order.trackingNumber}` : null,
    order.expectedDeliveryAt ? `Livraison prévue le ${formatWhen(order.expectedDeliveryAt)}` : null,
  ]);
}

// --- Fiche produit ---------------------------------------------------------------------

const PRODUCT_STEPS: Record<string, Step> = {
  created: { icon: 'add_circle', tone: 'primary', title: 'Fiche créée' },
  updated: { icon: 'edit', tone: 'info', title: 'Fiche modifiée' },
  archived: { icon: 'archive', tone: 'warning', title: 'Fiche archivée — retirée de la boutique' },
  restored: { icon: 'unarchive', tone: 'success', title: 'Fiche restaurée au catalogue' },
};

const IMPORTED: Step = { icon: 'cloud_download', tone: 'neutral', title: 'Fiche créée (import du catalogue)' };
const PRICE: Step = { icon: 'sell', tone: 'info', title: 'Prix' };

/** Prix d'un conditionnement, tels que pricing-service les a gardés. */
export interface VariantPrices {
  ref: string;
  entries: PriceHistoryEntry[];
}

/** Vie d'une fiche, le plus récent d'abord : actions de la console et prix. */
export function productTimeline(history: ProductHistory, prices: VariantPrices[]): TimelineEntry[] {
  const entries: TimelineEntry[] = history.events.map((event) =>
    entry(`fiche-${event.id}`, event.at, PRODUCT_STEPS[event.action] ?? PRODUCT_STEPS['updated'], {
      actor: event.actor,
      changes: event.changes,
    }),
  );
  // Fiches importées : pas d'action « created », on date la création quand même.
  if (!history.events.some((event) => event.action === 'created')) {
    entries.push(
      entry('import', history.createdAt, IMPORTED, {
        details: ['Fiche reprise du catalogue fournisseur, avant le suivi des modifications.'],
      }),
    );
  }
  prices.forEach(({ ref, entries: list }) => {
    const sorted = [...list].sort((a, b) => time(a.validFrom) - time(b.validFrom));
    sorted.forEach((price, i) => {
      const previous = sorted[i - 1];
      entries.push(
        entry(`prix-${ref}-${i}`, price.validFrom, PRICE, {
          title: `Prix de ${ref} : ${money(price.amountHt)} DH HT`,
          details: present([
            previous ? `Avant : ${money(previous.amountHt)} DH HT` : 'Premier prix enregistré',
            price.validTo ? `En vigueur jusqu'au ${formatWhen(price.validTo)}` : 'Prix en vigueur',
          ]),
        }),
      );
    });
  });
  return newestFirst(entries);
}

// --- Stock ---------------------------------------------------------------------------------

/** Mouvements d'une référence, le plus récent d'abord. */
export function stockTimeline(events: StockEvent[], orderRef: (orderId: number) => string): TimelineEntry[] {
  return newestFirst(
    events.map((event, i) => {
      const step = STOCK_STEPS[event.kind] ?? { icon: 'sync', tone: 'neutral' as Tone, title: event.kind };
      const order = event.orderId ? orderRef(event.orderId) : null;
      const quantity = event.quantity ?? 0;
      const title =
        event.kind === 'adjustment'
          ? `Saisie du stock${event.warehouse ? ` — ${event.warehouse}` : ''}`
          : event.kind === 'average_delay'
            ? step.title
            : event.kind === 'reserved'
              ? `Réservé : ${quantity} pour la commande ${order}`
              : event.kind === 'shipped'
                ? `Sorti du stock : ${quantity} — commande ${order} expédiée`
                : `Rendu au stock : ${quantity} — commande ${order} annulée`;
      return entry(`mouvement-${i}`, event.at, step, {
        title,
        actor: event.actor,
        changes: event.changes,
        details: present([
          event.orderId && event.warehouse ? `Dépôt : ${event.warehouse}` : null,
          event.kind === 'average_delay' ? "S'applique à tous les conditionnements du produit." : null,
        ]),
        orderId: event.orderId,
      });
    }),
  );
}
