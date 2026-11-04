import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { AuthService } from '../../../core/services/auth-service';
import { CartService, FREE_SHIPPING_THRESHOLD } from '../../../core/services/cart-service';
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

  protected readonly freeShippingThreshold = FREE_SHIPPING_THRESHOLD;
  protected readonly conventionCode = signal('');
  protected readonly conventionApplied = signal(false);
  /** « Vider le panier » demande une confirmation avant d'effacer les lignes. */
  protected readonly confirmingClear = signal(false);

  protected readonly missingForFreeShipping = computed(() =>
    Math.max(0, this.freeShippingThreshold - this.cart.totals().subtotalHt),
  );

  protected applyConvention(): void {
    if (this.conventionCode().trim()) {
      this.conventionApplied.set(true);
    }
  }

  protected clearCart(): void {
    this.cart.clear();
    this.confirmingClear.set(false);
  }

  protected checkout(): void {
    this.router.navigate(['/commande']);
  }

  protected convertToQuote(): void {
    this.router.navigate(['/devis'], { queryParams: { depuis: 'panier' } });
  }
}
