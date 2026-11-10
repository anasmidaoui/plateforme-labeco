import { Component, computed, input } from '@angular/core';

import { StockStatus } from '../../core/models/catalog';

/** Pastille de disponibilité reprise des maquettes (vert / ambre / rouge). */
@Component({
  selector: 'app-stock-badge',
  template: `
    <span class="inline-flex items-center gap-1 px-2 py-0.5 rounded font-label-md text-body-sm font-semibold"
          [class]="palette().chip">
      <span class="w-1.5 h-1.5 rounded-full" [class]="palette().dot"></span>
      {{ label() }}
    </span>
  `,
})
export class StockBadge {
  readonly status = input.required<StockStatus>();
  readonly leadTime = input<string>('48h');
  readonly quantity = input<number | null>(null);

  protected readonly label = computed(() => {
    switch (this.status()) {
      case 'in-stock':
        return `En stock (${this.leadTime()})`;
      case 'low-stock':
        return this.quantity() !== null ? `Stock limité (${this.quantity()} unités)` : 'Stock limité';
      case 'on-order':
        return `Sur commande (${this.leadTime()})`;
      case 'average-delay':
        return `Délai moyen : ${this.leadTime()}`;
      default:
        return 'Rupture usine';
    }
  });

  protected readonly palette = computed(() => {
    switch (this.status()) {
      case 'in-stock':
        return { chip: 'bg-emerald-500/10 text-emerald-700', dot: 'bg-emerald-500' };
      case 'low-stock':
        return { chip: 'bg-amber-500/10 text-amber-700', dot: 'bg-amber-500' };
      case 'on-order':
        return { chip: 'bg-secondary-container/60 text-on-secondary-container', dot: 'bg-secondary' };
      case 'average-delay':
        return { chip: 'bg-sky-500/10 text-sky-800', dot: 'bg-sky-500' };
      default:
        return { chip: 'bg-red-500/10 text-red-700', dot: 'bg-red-500' };
    }
  });
}
