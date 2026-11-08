import { Component, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Product } from '../../core/models/catalog';
import { CartService } from '../../core/services/cart-service';
import { FavoritesService } from '../../core/services/favorites-service';
import { DirhamPipe } from '../pipes/dirham-pipe';
import { RatingStars } from './rating-stars';
import { StockBadge } from './stock-badge';

/** Carte produit des grilles catalogue, accueil et résultats de recherche. */
@Component({
  selector: 'app-product-card',
  imports: [RouterLink, DirhamPipe, StockBadge, RatingStars],
  templateUrl: './product-card.html',
})
export class ProductCard {
  readonly product = input.required<Product>();
  /** `grid` pour les vignettes, `list` pour la vue en lignes du catalogue. */
  readonly layout = input<'grid' | 'list'>('grid');

  private readonly cart = inject(CartService);
  protected readonly favorites = inject(FavoritesService);
  protected readonly justAdded = signal(false);

  protected addToCart(): void {
    this.cart.add(this.product());
    this.justAdded.set(true);
    setTimeout(() => this.justAdded.set(false), 1800);
  }
}
