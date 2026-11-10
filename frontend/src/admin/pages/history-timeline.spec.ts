import { Invoice } from '../../core/models/billing';
import { OrderFile, OrderHistory, ProductHistory, StockEvent } from '../api/admin-history-api';
import { formatWhen, orderTimeline, productTimeline, stockTimeline } from './history-timeline';

const FILE = {
  id: 600,
  reference: 'CMD-2026-0600',
  status: 'expediee',
  statusLabel: 'Expédiée',
  placedAt: '2026-11-10T08:00:00Z',
  carrier: 'CTM Messagerie',
  trackingNumber: 'CTM-42',
  expectedDeliveryAt: '2026-11-12',
  lines: [
    { ref: 'ACN-2500', name: 'Acétonitrile', packaging: '2,5 L', variantId: 11, quantity: 2, unitPriceHt: 412, lineTotalHt: 824, lot: null },
  ],
} as unknown as OrderFile;

describe('Chronologies de la page Historique', () => {
  it('raconte la commande dans l’ordre : passée, validée, stock, expédiée, facture', () => {
    const history: OrderHistory = {
      order: FILE,
      events: [
        { from: 'en-preparation', fromLabel: 'En préparation', to: 'expediee', toLabel: 'Expédiée', actor: 'admin@labeco.ma', note: null, at: '2026-11-10T15:00:00Z' },
        { from: null, fromLabel: null, to: 'en-attente', toLabel: 'En attente de validation', actor: 'client@labo.ma', note: 'Commande passée en ligne', at: '2026-11-10T08:00:00Z' },
        { from: 'en-attente', fromLabel: 'En attente de validation', to: 'validee', toLabel: 'Validée', actor: 'admin@labeco.ma', note: 'Paiement reçu', at: '2026-11-10T09:00:00Z' },
      ],
    };
    const stock: StockEvent[] = [
      { kind: 'reserved', at: '2026-11-10T08:00:01Z', actor: null, variantId: 11, warehouse: 'Dépôt central', changes: [], orderId: 600, quantity: 2 },
    ];
    const invoices = [
      { id: '9', number: 'FAC-2026-00012', orderId: '600', status: 'emise', issuedAt: '2026-11-10T16:00:00Z', totalTtc: 988.8 },
    ] as Invoice[];

    const entries = orderTimeline(history, stock, invoices);

    expect(entries.map((entry) => entry.title)).toEqual([
      'Commande passée en ligne',
      'Stock réservé : 2 × ACN-2500',
      'Commande validée',
      'Commande expédiée',
      'Facture FAC-2026-00012 émise',
    ]);
    expect(entries[0].actor).toBe('client@labo.ma');
    expect(entries[2].details).toEqual(['En attente de validation → Validée', 'Note : Paiement reçu']);
    expect(entries[3].details).toContain('Suivi : CTM-42');
    expect(entries[4].details[0]).toMatch(/^Montant : 988,80 DH TTC$/);
  });

  it('date la création d’une fiche importée et suit l’évolution des prix', () => {
    const history: ProductHistory = {
      slug: 'acn',
      name: 'Acétonitrile',
      active: true,
      createdAt: '2026-01-05T10:00:00Z',
      updatedAt: '2026-11-10T08:00:00Z',
      events: [
        { id: 1, action: 'updated', actor: 'admin@labeco.ma', changes: [{ field: 'Marque', before: 'VWR', after: 'Merck' }], at: '2026-11-10T08:00:00Z' },
      ],
    };

    const entries = productTimeline(history, [
      { ref: 'ACN-2500', entries: [
        { amountHt: 400, validFrom: '2026-02-01', validTo: '2026-06-01' },
        { amountHt: 412, validFrom: '2026-06-01', validTo: null },
      ] },
    ]);

    expect(entries.map((entry) => entry.title)).toEqual([
      'Fiche modifiée',
      'Prix de ACN-2500 : 412,00 DH HT',
      'Prix de ACN-2500 : 400,00 DH HT',
      'Fiche créée (import du catalogue)',
    ]);
    expect(entries[0].changes).toEqual([{ field: 'Marque', before: 'VWR', after: 'Merck' }]);
    expect(entries[1].details).toEqual(['Avant : 400,00 DH HT', 'Prix en vigueur']);
  });

  it('relie les mouvements de stock à la référence de leur commande', () => {
    const entries = stockTimeline(
      [
        { kind: 'adjustment', at: '2026-11-09T10:00:00Z', actor: 'admin@labeco.ma', variantId: 11, warehouse: 'Dépôt central', changes: [{ field: 'En stock', before: '0', after: '30' }], orderId: null, quantity: null },
        { kind: 'shipped', at: '2026-11-10T15:00:00Z', actor: null, variantId: 11, warehouse: 'Dépôt central', changes: [], orderId: 600, quantity: 2 },
      ],
      (orderId) => (orderId === 600 ? 'CMD-2026-0600' : `n° ${orderId}`),
    );

    expect(entries[0].title).toBe('Sorti du stock : 2 — commande CMD-2026-0600 expédiée');
    expect(entries[0].orderId).toBe(600);
    expect(entries[1].title).toBe('Saisie du stock — Dépôt central');
    expect(entries[1].actor).toBe('admin@labeco.ma');
  });

  it('écrit les dates à la française', () => {
    expect(formatWhen('2026-11-10')).toBe('10/11/2026');
    expect(formatWhen('2026-11-10T08:00:00Z')).toMatch(/^10\/11\/2026 à \d{2}:\d{2}$/);
  });
});
