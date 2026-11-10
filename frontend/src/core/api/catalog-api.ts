import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map, of } from 'rxjs';

import { CATEGORIES, QUICK_ACCESS } from '../data/categories';
import { PRODUCTS } from '../data/products';
import { Category, Product, ProductDepot, QuickAccessItem } from '../models/catalog';

/**
 * Frontière avec le backend catalogue. Les composants ne dépendent que de
 * cette abstraction : brancher l'API réelle consiste à fournir
 * `HttpCatalogApi` à la place de `MockCatalogApi` dans `app.config.ts`, sans
 * toucher aux écrans.
 */
export abstract class CatalogApi {
  abstract getProducts(): Observable<Product[]>;
  abstract getCategories(): Observable<Category[]>;
  abstract getQuickAccess(): Observable<QuickAccessItem[]>;

  /**
   * Fiche complète d'un produit : description, spécifications et
   * conditionnements, que la liste ne transporte pas.
   */
  abstract getProduct(slug: string): Observable<Product | undefined>;
}

@Injectable()
export class MockCatalogApi extends CatalogApi {
  getProducts(): Observable<Product[]> {
    return of(PRODUCTS);
  }

  getCategories(): Observable<Category[]> {
    return of(CATEGORIES);
  }

  getQuickAccess(): Observable<QuickAccessItem[]> {
    return of(QUICK_ACCESS);
  }

  getProduct(slug: string): Observable<Product | undefined> {
    return of(PRODUCTS.find((product) => product.slug === slug));
  }
}

/** Charge utile d'une carte produit renvoyée par catalog-service. */
export interface ApiCard {
  id: string;
  ref: string;
  slug: string;
  name: string;
  shortName: string;
  brand: string;
  categoryId: string;
  subCategory: string;
  cas?: string;
  formula?: string;
  packaging: string;
  unit: string;
  variantCount: number;
  price: number | null;
  priceTiers: { minQty: number; unitPrice: number }[];
  stockStatus: string;
  stockQty: number;
  leadTime: string;
  rating: number | null;
  reviewCount: number;
  image: string | null;
  imageAlt: string;
  hazards: string[];
  isNew: boolean;
  isPromo: boolean;
}

export interface ApiPage<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
  totalPages: number;
}

interface ApiVariant {
  id: string;
  ref: string;
  packaging: string;
  unit: string;
  designation?: string;
  price: number | null;
  priceTiers: { minQty: number; unitPrice: number }[];
  stockStatus: string;
  stockQty: number;
  leadTime: string;
  depots?: ProductDepot[];
}

interface ApiDetail extends ApiCard {
  purity?: string;
  molarMass?: string;
  coldChain?: string;
  description?: string;
  highlights?: string[];
  keywords?: string[];
  specs?: { label: string; value: string; mono?: boolean }[];
  certifications?: string;
  variants: ApiVariant[];
}

interface ApiCategory {
  id: string;
  slug: string;
  name: string;
  icon: string;
  bullets: string[];
  productCount: number;
  subcategories?: { slug: string; name: string; count: number }[] | null;
}

/**
 * Implémentation réelle, adossée à catalog-service.
 *
 * Le catalogue entier (3 870 familles) est chargé en une requête : le front
 * filtre, trie et pagine en mémoire, exactement comme avec les données de
 * démonstration. À ce volume la réponse pèse environ 350 Ko compressée.
 * Au-delà, il faudra passer la recherche et la pagination côté serveur —
 * catalog-service les expose déjà.
 */
@Injectable()
export class HttpCatalogApi extends CatalogApi {
  private readonly http = inject(HttpClient);

  /** Relayé par nginx vers catalog-service ; même origine, donc pas de CORS. */
  private readonly base = '/api/catalog';

  /** Les images VWR sont servies par nginx sous /vwr/. */
  private static readonly MEDIA_PREFIX = '/vwr/';

  getProducts(): Observable<Product[]> {
    return this.http
      .get<ApiPage<ApiCard>>(`${this.base}/products`, { params: { size: 4000 } })
      .pipe(map((page) => page.items.map((card) => HttpCatalogApi.toProduct(card))));
  }

  getCategories(): Observable<Category[]> {
    return this.http.get<ApiCategory[]>(`${this.base}/categories`).pipe(
      map((categories) =>
        categories.map((category) => ({
          id: category.slug,
          slug: category.slug,
          name: category.name,
          icon: category.icon || 'science',
          bullets: category.bullets ?? [],
          description: '',
          productCount: category.productCount,
          subcategories: category.subcategories ?? [],
        })),
      ),
    );
  }

  getQuickAccess(): Observable<QuickAccessItem[]> {
    // Pas encore d'endpoint dédié : ces raccourcis sont éditoriaux, pas
    // catalogue. Ils restent servis depuis les données locales.
    return of(QUICK_ACCESS);
  }

  getProduct(slug: string): Observable<Product | undefined> {
    return this.http
      .get<ApiDetail>(`${this.base}/products/${encodeURIComponent(slug)}`)
      .pipe(map((detail) => HttpCatalogApi.toDetail(detail)));
  }

  // --- Conversion vers le modèle du front ----------------------------------

  /** Chemin d'une image VWR, ou l'illustration par défaut. */
  static image(path: string | null): string {
    if (!path) {
      return 'assets/img/placeholder-produit.svg';
    }
    return path.startsWith('http') ? path : HttpCatalogApi.MEDIA_PREFIX + path;
  }

  /** Carte de l'API vers le modèle du front ; partagée avec la recherche. */
  static toProduct(card: ApiCard): Product {
    return {
      id: card.id,
      ref: card.ref,
      slug: card.slug,
      name: card.name,
      shortName: card.shortName || card.name,
      brand: card.brand || '',
      categoryId: card.categoryId,
      subCategory: card.subCategory,
      cas: card.cas || undefined,
      formula: card.formula || undefined,
      packaging: card.packaging,
      unit: card.unit || 'unité',
      price: card.price ?? 0,
      priceTiers: (card.priceTiers ?? []).map((tier) => ({
        minQty: tier.minQty,
        unitPrice: tier.unitPrice,
      })),
      stockStatus: (card.stockStatus as Product['stockStatus']) ?? 'out-of-stock',
      stockQty: card.stockQty ?? 0,
      leadTime: card.leadTime || '48h',
      rating: card.rating ?? 0,
      reviewCount: card.reviewCount ?? 0,
      image: HttpCatalogApi.image(card.image),
      imageAlt: card.imageAlt || card.name,
      gallery: [],
      hazards: (card.hazards ?? []) as Product['hazards'],
      // Champs absents de la liste : la fiche produit les complète à l'ouverture.
      highlights: [],
      specs: [],
      documents: [],
      description: '',
      keywords: [],
      isNew: card.isNew,
      isPromo: card.isPromo,
    };
  }

  private static toDetail(detail: ApiDetail): Product {
    // La fiche renvoie la famille et ses conditionnements ; on retient le
    // premier comme référence affichée, le sélecteur exposera les autres.
    const first = detail.variants?.[0];
    const base = HttpCatalogApi.toProduct({
      ...detail,
      ref: first?.ref ?? detail.ref ?? '',
      packaging: first?.packaging ?? detail.packaging ?? '',
      unit: first?.unit ?? detail.unit ?? 'unité',
      price: first?.price ?? null,
      priceTiers: first?.priceTiers ?? [],
      stockStatus: first?.stockStatus ?? 'out-of-stock',
      stockQty: first?.stockQty ?? 0,
      leadTime: first?.leadTime ?? '48h',
      variantCount: detail.variants?.length ?? 1,
    });

    return {
      ...base,
      depots: first?.depots ?? [],
      formula: detail.formula || undefined,
      purity: detail.purity || undefined,
      molarMass: detail.molarMass || undefined,
      coldChain: detail.coldChain || undefined,
      description: detail.description || '',
      highlights: detail.highlights ?? [],
      keywords: detail.keywords ?? [],
      specs: (detail.specs ?? []).filter((spec) => spec.label),
      documents: [],
    };
  }
}
