import { DecimalPipe } from '@angular/common';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { toSignal } from '@angular/core/rxjs-interop';

import { CartService, VAT_RATE } from '../../../core/services/cart-service';
import { CatalogService } from '../../../core/services/catalog-service';
import { FavoritesService } from '../../../core/services/favorites-service';
import { VisitorGate } from '../../../core/services/visitor-gate';
import { DirhamPipe } from '../../../shared/pipes/dirham-pipe';
import { ProductCard } from '../../../shared/ui/product-card';
import { RatingStars } from '../../../shared/ui/rating-stars';
import { StockBadge } from '../../../shared/ui/stock-badge';
import { ProductReviews } from './product-reviews';

type ProductTab = 'description' | 'caracteristiques' | 'compatibilites' | 'avis';

@Component({
  selector: 'app-product-page',
  imports: [RouterLink, DecimalPipe, DirhamPipe, ProductCard, ProductReviews, RatingStars, StockBadge],
  templateUrl: './product-page.html',
})
export class ProductPage {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly cart = inject(CartService);
  private readonly gate = inject(VisitorGate);
  protected readonly catalog = inject(CatalogService);
  protected readonly favorites = inject(FavoritesService);

  private readonly params = toSignal(this.route.paramMap, {
    initialValue: this.route.snapshot.paramMap,
  });

  protected readonly product = computed(() => {
    const slug = this.params().get('slug') ?? '';
    return this.catalog.productBySlug(slug);
  });

  constructor() {
    // Description, spécifications et conditionnements ne voyagent pas dans la
    // liste du catalogue : on les demande à l'ouverture de la fiche. Le signal
    // du catalogue est mis à jour, l'écran se réaffiche de lui-même.
    effect(() => this.catalog.ensureDetail(this.params().get('slug') ?? ''));
  }

  protected readonly category = computed(() => {
    const product = this.product();
    return product ? this.catalog.categoryById(product.categoryId) : undefined;
  });

  protected readonly related = computed(() => {
    const product = this.product();
    return product ? this.catalog.relatedTo(product, 4) : [];
  });

  /** Vues de la galerie : image principale puis prises de vue complémentaires. */
  protected readonly views = computed(() => {
    const product = this.product();
    if (!product) {
      return [];
    }
    return product.gallery.length
      ? product.gallery
      : [{ src: product.image, label: 'Vue produit' }];
  });

  protected readonly selectedView = signal(0);
  protected readonly quantity = signal(1);
  protected readonly tab = signal<ProductTab>('description');
  protected readonly added = signal(false);

  /** Prix unitaire effectif au palier correspondant à la quantité saisie. */
  protected readonly unitPrice = computed(() => {
    const product = this.product();
    if (!product) {
      return 0;
    }
    const tier = [...product.priceTiers]
      .sort((a, b) => a.minQty - b.minQty)
      .filter((candidate) => this.quantity() >= candidate.minQty)
      .pop();
    return tier?.unitPrice ?? product.price;
  });

  protected readonly totalTtc = computed(() => this.unitPrice() * (1 + VAT_RATE));

  /** Dépôts qui peuvent expédier tout de suite (page Dépôts de la console). */
  protected readonly stockedDepots = computed(() =>
    (this.product()?.depots ?? []).filter((depot) => depot.qtyAvailable > 0),
  );

  /** Prochain réapprovisionnement daté, tous dépôts confondus. */
  protected readonly nextRestock = computed(() => {
    const dated = (this.product()?.depots ?? [])
      .filter((depot) => !!depot.restockEta)
      .sort((a, b) => (a.restockEta ?? '').localeCompare(b.restockEta ?? ''));
    const first = dated[0];
    return first
      ? { name: first.name, date: (first.restockEta ?? '').split('-').reverse().join('/') }
      : null;
  });

  protected readonly services = [
    {
      icon: 'local_shipping',
      title: 'Livraison sur palette sécurisée avec hayon',
      text: 'Prise de rendez-vous avec le laboratoire avant déchargement.',
    },
    {
      icon: 'engineering',
      title: 'Installation, qualification IQ/OQ & mise en service',
      text: 'Prestation effectuée par notre ingénieur biomédical agréé (option).',
    },
    {
      icon: 'support_agent',
      title: 'Support technique direct & pièces détachées 10 ans',
      text: 'Atelier central et SAV basés au Maroc, intervention sous 48h.',
    },
  ];

  protected setQuantity(value: number): void {
    this.quantity.set(Math.max(1, Math.min(999, Math.round(value) || 1)));
  }

  /** Visiteur : vers la connexion, qui ramène ensuite sur cette fiche. */
  protected addToCart(): boolean {
    const product = this.product();
    if (!product || !this.gate.allow()) {
      return false;
    }
    this.cart.add(product, this.quantity());
    this.added.set(true);
    setTimeout(() => this.added.set(false), 2000);
    return true;
  }

  protected buyNow(): void {
    if (this.addToCart()) {
      this.router.navigate(['/panier']);
    }
  }
}
