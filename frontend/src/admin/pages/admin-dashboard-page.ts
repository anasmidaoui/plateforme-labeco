import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ORDER_STATUS_LABELS, QUOTE_STATUS_LABELS } from '../../core/models/commerce';
import { CatalogService } from '../../core/services/catalog-service';
import { CommerceService } from '../../core/services/commerce-service';
import { DirhamPipe } from '../../shared/pipes/dirham-pipe';

interface MonthPoint {
  label: string;
  reagents: number;
  equipment: number;
}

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

  /** Série sur 12 mois : réactifs vs équipements, en milliers de DH HT. */
  protected readonly series: MonthPoint[] = [
    { label: 'Oct', reagents: 620, equipment: 410 },
    { label: 'Nov', reagents: 680, equipment: 380 },
    { label: 'Déc', reagents: 910, equipment: 520 },
    { label: 'Jan', reagents: 740, equipment: 430 },
    { label: 'Fév', reagents: 790, equipment: 470 },
    { label: 'Mar', reagents: 880, equipment: 610 },
    { label: 'Avr', reagents: 820, equipment: 540 },
    { label: 'Mai', reagents: 900, equipment: 580 },
    { label: 'Juin', reagents: 860, equipment: 620 },
    { label: 'Juil', reagents: 780, equipment: 450 },
    { label: 'Août', reagents: 700, equipment: 390 },
    { label: 'Sep', reagents: 950, equipment: 640 },
  ];

  private readonly chartWidth = 720;
  private readonly chartHeight = 220;

  private readonly maxValue = computed(() =>
    Math.max(...this.series.map((point) => point.reagents + point.equipment)),
  );

  /** Tracés des deux aires empilées du graphique de chiffre d'affaires. */
  protected readonly reagentPath = computed(() => this.buildPath((point) => point.reagents));
  protected readonly totalPath = computed(() =>
    this.buildPath((point) => point.reagents + point.equipment),
  );

  protected readonly stockAlerts = computed(() =>
    this.catalog
      .products()
      .filter((product) => product.stockStatus === 'low-stock' || product.stockStatus === 'out-of-stock' || product.stockStatus === 'on-order')
      .slice(0, 6),
  );

  protected readonly coldChainLots = computed(() =>
    this.catalog.products().filter((product) => !!product.coldChain).length,
  );

  protected readonly recentOrders = computed(() => this.commerce.orders().slice(0, 6));
  protected readonly recentQuotes = computed(() => this.commerce.quotes().slice(0, 4));

  protected x(index: number): number {
    return (index / (this.series.length - 1)) * this.chartWidth;
  }

  protected y(value: number): number {
    return this.chartHeight - (value / this.maxValue()) * (this.chartHeight - 20);
  }

  private buildPath(pick: (point: MonthPoint) => number): string {
    const line = this.series
      .map((point, index) => `${index === 0 ? 'M' : 'L'} ${this.x(index).toFixed(1)} ${this.y(pick(point)).toFixed(1)}`)
      .join(' ');
    return `${line} L ${this.chartWidth} ${this.chartHeight} L 0 ${this.chartHeight} Z`;
  }
}
