import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { CatalogService } from '../../../core/services/catalog-service';

/**
 * Point d'entrée du catalogue : les divisions présentées en cartes, chacune
 * menant au catalogue filtré.
 *
 * Basculer un acheteur directement dans 3 870 références n'aide personne — il
 * choisit d'abord un rayon.
 */
@Component({
  selector: 'app-divisions-page',
  imports: [RouterLink],
  templateUrl: './divisions-page.html',
})
export class DivisionsPage {
  protected readonly catalog = inject(CatalogService);

  protected readonly divisions = computed(() => this.catalog.categories());

  protected readonly totalProducts = computed(() =>
    this.divisions().reduce((sum, division) => sum + division.productCount, 0),
  );
}
