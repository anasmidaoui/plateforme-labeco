import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Product } from '../../core/models/catalog';
import { ORDER_STATUS_LABELS, Order, QUOTE_STATUS_LABELS } from '../../core/models/commerce';
import { CatalogService } from '../../core/services/catalog-service';
import { CommerceService } from '../../core/services/commerce-service';
import { DirhamPipe } from '../../shared/pipes/dirham-pipe';
import {
  Column,
  MonthRevenue,
  SERIES_COLORS,
  axisLabel,
  columnDescription,
  niceScale,
  revenueColumns,
  revenueMix,
  shortAmount,
} from './revenue-chart';

type MonthPoint = MonthRevenue;

/** Divisions comptées comme « équipements » dans le graphique ; le reste est consommable. */
const EQUIPMENT_DIVISIONS = new Set(['equipements-et-instruments', 'mobilier-de-laboratoire']);

/**
 * Tableau de bord : tout est calculé à partir des vraies données (commandes
 * d'order-service, devis de quote-service, stock du catalogue). Rien n'est
 * saisi à la main ni simulé.
 */
@Component({
  selector: 'app-admin-dashboard-page',
  imports: [RouterLink, DirhamPipe],
  templateUrl: './admin-dashboard-page.html',
})
export class AdminDashboardPage {
  protected readonly commerce = inject(CommerceService);
  protected readonly catalog = inject(CatalogService);

  protected readonly orderLabels = ORDER_STATUS_LABELS;
  protected readonly quoteLabels = QUOTE_STATUS_LABELS;

  private readonly today = new Date();

  protected readonly colors = SERIES_COLORS;
  /** Le graphique, ou ses chiffres en tableau (même contenu, lisible sans survol). */
  protected readonly chartView = signal<'chart' | 'table'>('chart');
  /** Colonne survolée ou sélectionnée au clavier : son info-bulle est affichée. */
  protected readonly hovered = signal<number | null>(null);

  /** « novembre 2026 » */
  protected readonly monthLabel = new Intl.DateTimeFormat('fr-FR', { month: 'long', year: 'numeric' }).format(this.today);

  /** Commandes comptées dans le chiffre d'affaires : toutes sauf les annulées. */
  private readonly billableOrders = computed(() =>
    this.commerce.orders().filter((order) => order.status !== 'annulee'),
  );

  /** Les 12 derniers mois, le mois en cours compris. */
  protected readonly series = computed<MonthPoint[]>(() => {
    const months: MonthPoint[] = [];
    const short = new Intl.DateTimeFormat('fr-FR', { month: 'short' });
    const long = new Intl.DateTimeFormat('fr-FR', { month: 'long', year: 'numeric' });
    for (let back = 11; back >= 0; back--) {
      const date = new Date(this.today.getFullYear(), this.today.getMonth() - back, 1);
      months.push({
        key: monthKey(date),
        label: short.format(date),
        longLabel: long.format(date),
        equipment: 0,
        consumables: 0,
        orders: 0,
      });
    }
    const byKey = new Map(months.map((month) => [month.key, month]));
    const byRef = new Map(this.catalog.products().map((product) => [product.ref, product]));
    for (const order of this.billableOrders()) {
      const month = byKey.get(order.date.slice(0, 7));
      if (!month) {
        continue;
      }
      const equipment = Math.min(order.totalHt, equipmentShare(order, byRef));
      month.equipment += equipment;
      month.consumables += order.totalHt - equipment;
      month.orders++;
    }
    return months;
  });

  protected readonly revenueThisMonth = computed(() => total(this.series()[11]));
  protected readonly revenueLastMonth = computed(() => total(this.series()[10]));

  /** Évolution vs le mois précédent ; null sans chiffre d'affaires le mois précédent. */
  protected readonly growth = computed(() => {
    const previous = this.revenueLastMonth();
    return previous > 0 ? Math.round(((this.revenueThisMonth() - previous) / previous) * 1000) / 10 : null;
  });

  protected readonly chartEmpty = computed(() => this.series().every((point) => point.orders === 0));
  protected readonly peak = computed(() => Math.max(0, ...this.series().map(total)));

  /** Colonnes empilées par mois, sur des graduations rondes. */
  protected readonly scale = computed(() => niceScale(this.peak()));
  protected readonly columns = computed(() => revenueColumns(this.series(), this.scale()));
  protected readonly mix = computed(() => revenueMix(this.series()));
  protected readonly peakLabel = computed(() => shortAmount(this.peak()));
  protected readonly hoveredColumn = computed(() => {
    const index = this.hovered();
    return index === null ? null : (this.columns()[index] ?? null);
  });

  /** Toutes les références en alerte, la rupture d'abord : jamais tronqué au comptage. */
  protected readonly stockAlerts = computed(() => {
    const rank: Record<string, number> = { 'out-of-stock': 0, 'low-stock': 1, 'on-order': 2 };
    return this.catalog
      .products()
      .filter((product) => product.stockStatus in rank)
      .sort((a, b) => rank[a.stockStatus] - rank[b.stockStatus]);
  });

  protected readonly stockBreakdown = computed(() => {
    const alerts = this.stockAlerts();
    return {
      outOfStock: alerts.filter((product) => product.stockStatus === 'out-of-stock').length,
      low: alerts.filter((product) => product.stockStatus === 'low-stock').length,
      onOrder: alerts.filter((product) => product.stockStatus === 'on-order').length,
    };
  });

  protected readonly coldChainLots = computed(() =>
    this.catalog.products().filter((product) => !!product.coldChain).length,
  );

  /**
   * Délai moyen entre la demande et l'envoi du devis, sur les devis
   * réellement envoyés ; null tant qu'aucun ne l'a été.
   */
  protected readonly averageIssueDelay = computed(() => {
    const delays = this.commerce
      .quotes()
      .filter((quote) => quote.createdAt && quote.issuedAt)
      .map((quote) => Date.parse(quote.issuedAt!) - Date.parse(quote.createdAt!))
      .filter((delay) => delay >= 0);
    if (!delays.length) {
      return null;
    }
    return formatDuration(delays.reduce((sum, delay) => sum + delay, 0) / delays.length);
  });

  protected readonly recentOrders = computed(() => this.commerce.orders().slice(0, 6));

  /** Les demandes à chiffrer d'abord, puis les devis envoyés en attente de réponse. */
  protected readonly quotesToHandle = computed(() =>
    this.commerce
      .quotes()
      .filter((quote) => ['brouillon', 'envoyee', 'en-negociation'].includes(quote.status))
      .sort((a, b) => Number(b.status === 'brouillon') - Number(a.status === 'brouillon'))
      .slice(0, 4),
  );

  protected axisLabel(tick: number): string {
    return axisLabel(tick, this.scale().max);
  }

  protected columnDescription(column: Column): string {
    return columnDescription(column);
  }

  /**
   * Position de l'info-bulle : à droite de la colonne pour la première moitié
   * de l'année, à gauche pour la seconde, sans jamais sortir du graphique ni
   * couvrir la colonne qu'elle décrit.
   */
  protected tooltipPosition(index: number): { left: string | null; right: string | null } {
    const count = this.columns().length;
    if (index < count / 2) {
      return { left: `min(calc(${((index + 1) / count) * 100}% + 4px), calc(100% - 13rem))`, right: null };
    }
    return { left: null, right: `min(calc(${((count - index) / count) * 100}% + 4px), calc(100% - 13rem))` };
  }

  /**
   * Rapport du tableau de bord : les 12 mois du graphique, au format attendu
   * par Excel au Maroc (point-virgule, virgule décimale, UTF-8 avec BOM).
   */
  protected exportReport(): void {
    const amount = (value: number) => value.toFixed(2).replace('.', ',');
    const rows = [
      ['Mois', 'Commandes', 'CA HT total', 'Consommables & réactifs HT', 'Équipements & mobilier HT'],
      ...this.series().map((point) => [
        point.key,
        String(point.orders),
        amount(total(point)),
        amount(point.consumables),
        amount(point.equipment),
      ]),
      [],
      ['Commandes actives', String(this.commerce.stats().activeOrders)],
      ['Devis en attente', String(this.commerce.stats().pendingQuotes)],
      ['Références en alerte de stock', String(this.stockAlerts().length)],
    ];
    const csv = rows.map((row) => row.map((cell) => `"${cell.replaceAll('"', '""')}"`).join(';')).join('\r\n');
    const url = URL.createObjectURL(new Blob(['﻿' + csv], { type: 'text/csv;charset=utf-8' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = `rapport-labeco-${monthKey(this.today)}.csv`;
    link.click();
    URL.revokeObjectURL(url);
  }
}

function monthKey(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`;
}

function total(point: MonthPoint): number {
  return point.equipment + point.consumables;
}

/** Part HT des lignes d'équipement, d'après la division de chaque référence au catalogue. */
function equipmentShare(order: Order, byRef: Map<string, Product>): number {
  return order.lines
    .filter((line) => EQUIPMENT_DIVISIONS.has(byRef.get(line.ref)?.categoryId ?? ''))
    .reduce((sum, line) => sum + line.unitPrice * line.quantity, 0);
}

/** « 42 min », « 5 h », « 3 j ». */
function formatDuration(ms: number): string {
  const minutes = Math.round(ms / 60_000);
  if (minutes < 60) {
    return `${Math.max(minutes, 1)} min`;
  }
  const hours = Math.round(minutes / 60);
  return hours < 48 ? `${hours} h` : `${Math.round(hours / 24)} j`;
}
