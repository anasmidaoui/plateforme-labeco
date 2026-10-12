import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { AuthService } from '../../../core/services/auth-service';
import { CartService, FREE_SHIPPING_THRESHOLD } from '../../../core/services/cart-service';
import { CatalogService } from '../../../core/services/catalog-service';
import { DirhamPipe } from '../../../shared/pipes/dirham-pipe';
import { StockBadge } from '../../../shared/ui/stock-badge';

@Component({
  selector: 'app-cart-page',
  imports: [FormsModule, RouterLink, DirhamPipe, StockBadge],
  templateUrl: './cart-page.html',
})
export class CartPage {
  private readonly router = inject(Router);
  protected readonly cart = inject(CartService);
  protected readonly auth = inject(AuthService);
  protected readonly catalog = inject(CatalogService);

  protected readonly freeShippingThreshold = FREE_SHIPPING_THRESHOLD;
  protected readonly conventionCode = signal('');
  protected readonly conventionApplied = signal(false);

  /** Numéro de session panier, affiché comme dans les maquettes. */
  protected readonly sessionRef = `PAN-${new Date().getFullYear()}-${String(
    Math.floor(Math.random() * 90000) + 10000,
  )}`;

  /** Suggestions d'articles complémentaires sous le panier. */
  protected readonly suggestions = computed(() => {
    const inCart = new Set(this.cart.lines().map((line) => line.product.id));
    return this.catalog
      .products()
      .filter((product) => !inCart.has(product.id) && product.stockStatus === 'in-stock')
      .slice(0, 3);
  });

  protected readonly missingForFreeShipping = computed(() =>
    Math.max(0, this.freeShippingThreshold - this.cart.totals().subtotalHt),
  );

  protected applyConvention(): void {
    if (this.conventionCode().trim()) {
      this.conventionApplied.set(true);
    }
  }

  protected checkout(): void {
    this.router.navigate(['/commande']);
  }

  protected convertToQuote(): void {
    this.router.navigate(['/devis'], { queryParams: { depuis: 'panier' } });
  }
}
