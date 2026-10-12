import { Component, input } from '@angular/core';
import { DecimalPipe } from '@angular/common';

/** Note moyenne et nombre d'avis, format compact des cartes produit. */
@Component({
  selector: 'app-rating-stars',
  imports: [DecimalPipe],
  template: `
    <div class="flex items-center text-amber-500 font-label-md text-body-sm">
      <span class="material-symbols-outlined text-[15px]" style="font-variation-settings: 'FILL' 1;">star</span>
      <span class="ml-0.5 font-bold">{{ rating() | number: '1.1-1' }}</span>
      @if (reviews() !== null) {
        <span class="text-outline text-[11px] ml-0.5">({{ reviews() }})</span>
      }
    </div>
  `,
})
export class RatingStars {
  readonly rating = input.required<number>();
  readonly reviews = input<number | null>(null);
}
