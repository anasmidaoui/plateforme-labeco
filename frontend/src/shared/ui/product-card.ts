import { Component, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Product } from '../../core/models/catalog';
import { CartService } from '../../core/services/cart-service';
import { VisitorGate } from '../../core/services/visitor-gate';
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
  private readonly gate = inject(VisitorGate);
  protected readonly favorites = inject(FavoritesService);
  protected readonly justAdded = signal(false);

  /** Visiteur : vers la connexion, il ne peut que consulter. */
  protected addToCart(): void {
    if (!this.gate.allow()) {
      return;
    }
    this.cart.add(this.product());
    this.justAdded.set(true);
    setTimeout(() => this.justAdded.set(false), 1800);
  }
}
