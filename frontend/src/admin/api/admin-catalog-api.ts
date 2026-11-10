import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map } from 'rxjs';

import { StockStatus } from '../../core/models/catalog';
import { toUserErrorWith } from '../../core/api/auth-api';

/** Conditionnement d'une fiche ; prix et stock se règlent par variante. */
export interface AdminVariant {
  id: string;
  ref: string;
  packaging: string;
  unit: string;
  designation?: string | null;
  active: boolean;
}

/** Fiche éditable, produit archivé compris. */
export interface AdminProduct {
  id: string;
  slug: string;
  name: string;
  shortName: string;
  brand: string;
  categorySlug: string;
  categoryName: string;
  divisionSlug: string;
  cas?: string | null;
  formula?: string | null;
  purity?: string | null;
  description?: string | null;
  highlights: string[];
  keywords: string[];
  isNew: boolean;
  isPromo: boolean;
  active: boolean;
  image?: string | null;
  variants: AdminVariant[];
}

export interface ProductUpdate {
  name: string;
  shortName: string;
  brand: string;
  categorySlug: string;
  cas: string;
  formula: string;
  purity: string;
  description: string;
  highlights: string[];
  keywords: string[];
  isNew: boolean;
  isPromo: boolean;
}

export interface NewProduct {
  name: string;
  shortName: string;
  brand: string;
  categorySlug: string;
  cas: string;
  formula: string;
  description: string;
  ref: string;
  packaging: string;
  unit: string;
}

export interface ArchivedProduct {
  slug: string;
  name: string;
  ref: string | null;
  brand: string;
  archivedAt: string;
}

/** Catégorie de rattachement (niveau 2) et sa division. */
export interface AdminCategory {
  slug: string;
  name: string;
  divisionSlug: string;
  divisionName: string;
}

/** Marque et nombre de références qui la portent. */
export interface AdminBrand {
  slug: string;
  name: string;
  website?: string | null;
  /** Adresse de l'image, null sans logo ; elle change à chaque nouveau logo. */
  logoUrl?: string | null;
  activeProducts: number;
  archivedProducts: number;
  createdAt: string;
}

export interface NewBrand {
  name: string;
  website: string;
}

export interface VariantPrice {
  amountHt: number;
  tiers: { minQty: number; unitPrice: number }[];
}

export interface PriceHistoryEntry {
  amountHt: number;
  validFrom: string;
  validTo?: string | null;
}

export interface WarehouseStock {
  code: string;
  name: string;
  city: string;
  qtyOnHand: number;
  qtyReserved: number;
  lowStockThreshold: number;
  leadTime: string;
  restockEta?: string | null;
}

export interface WarehouseStockInput {
  code: string;
  qtyOnHand: number;
  lowStockThreshold: number;
  leadTime: string;
  restockEta: string | null;
}

/** Dépôt géré depuis la console, avec ce qu'il contient. */
export interface AdminWarehouse {
  /** Clé de la saisie du stock : courte, en majuscules, fixée à la création. */
  code: string;
  name: string;
  city: string;
  /** Références ayant du stock dans ce dépôt. */
  references: number;
  unitsOnHand: number;
  unitsReserved: number;
}

export interface WarehouseInput {
  code: string;
  name: string;
  city: string;
}

/** Stock par entrepôt et pastille qui en résulte au catalogue. */
export interface StockView {
  warehouses: WarehouseStock[];
  stockStatus: StockStatus;
  qtyAvailable: number;
  /** Délai moyen d'approvisionnement, en jours ; null s'il n'y en a pas. */
  averageDelayDays: number | null;
}

/**
 * Frontière avec la gestion du catalogue. Chaque donnée est écrite par le
 * service qui la possède : la fiche par catalog-service, le prix par
 * pricing-service, le stock par inventory-service.
 */
export abstract class AdminCatalogApi {
  abstract product(slug: string): Observable<AdminProduct>;
  abstract update(slug: string, update: ProductUpdate): Observable<AdminProduct>;
  abstract setActive(slug: string, active: boolean): Observable<AdminProduct>;
  abstract create(product: NewProduct): Observable<AdminProduct>;
  abstract archived(): Observable<ArchivedProduct[]>;
  abstract categories(): Observable<AdminCategory[]>;
  abstract brands(): Observable<AdminBrand[]>;
  abstract createBrand(brand: NewBrand): Observable<AdminBrand>;
  /** Nom et site ; le slug ne change pas. */
  abstract updateBrand(slug: string, brand: NewBrand): Observable<AdminBrand>;
  /** Le fichier tel quel : PNG, JPEG ou WebP, 512 Ko au plus. */
  abstract setBrandLogo(slug: string, logo: Blob): Observable<AdminBrand>;
  abstract removeBrandLogo(slug: string): Observable<AdminBrand>;
  /** null si la variante n'a encore aucun prix. */
  abstract currentPrice(variantId: string): Observable<number | null>;
  abstract priceHistory(variantId: string): Observable<PriceHistoryEntry[]>;
  abstract setPrice(variantId: string, amountHt: number): Observable<VariantPrice>;
  abstract stock(variantId: string): Observable<StockView>;
  abstract setStock(variantId: string, warehouses: WarehouseStockInput[]): Observable<StockView>;
  /**
   * Délai moyen d'un produit, pour tous ses conditionnements : affiché
   * « Délai moyen : N j » quand le stock est épuisé. null le retire.
   */
  abstract setAverageDelay(variantIds: string[], days: number | null): Observable<void>;
  abstract warehouses(): Observable<AdminWarehouse[]>;
  abstract createWarehouse(warehouse: WarehouseInput): Observable<AdminWarehouse>;
  /** Nom et ville ; le code ne change pas. */
  abstract updateWarehouse(code: string, warehouse: WarehouseInput): Observable<AdminWarehouse>;
  /** Refusé tant que le dépôt contient du stock. */
  abstract deleteWarehouse(code: string): Observable<void>;
}

const catalogError = toUserErrorWith(
  "catalog-service ne répond pas : la fiche n'a pas été enregistrée.",
);
const brandError = toUserErrorWith("catalog-service ne répond pas : la marque n'a pas été enregistrée.");
const logoError = toUserErrorWith("catalog-service ne répond pas : le logo n'a pas été enregistré.");
const pricingError = toUserErrorWith(
  "pricing-service ne répond pas : le prix n'a pas été enregistré.",
);
const stockError = toUserErrorWith(
  "inventory-service ne répond pas : le stock n'a pas été enregistré.",
);
const warehouseError = toUserErrorWith("inventory-service ne répond pas : les dépôts n'ont pas été modifiés.");

@Injectable()
export class HttpAdminCatalogApi extends AdminCatalogApi {
  private readonly http = inject(HttpClient);
  private readonly catalog = '/api/catalog/admin';
  private readonly pricing = '/api/pricing/admin';
  private readonly inventory = '/api/inventory/admin';

  product(slug: string): Observable<AdminProduct> {
    return this.http
      .get<AdminProduct>(`${this.catalog}/products/${encodeURIComponent(slug)}`)
      .pipe(catchError(catalogError));
  }

  update(slug: string, update: ProductUpdate): Observable<AdminProduct> {
    return this.http
      .put<AdminProduct>(`${this.catalog}/products/${encodeURIComponent(slug)}`, update)
      .pipe(catchError(catalogError));
  }

  setActive(slug: string, active: boolean): Observable<AdminProduct> {
    return this.http
      .patch<AdminProduct>(`${this.catalog}/products/${encodeURIComponent(slug)}/active`, {
        active,
      })
      .pipe(catchError(catalogError));
  }

  create(product: NewProduct): Observable<AdminProduct> {
    return this.http
      .post<AdminProduct>(`${this.catalog}/products`, product)
      .pipe(catchError(catalogError));
  }

  archived(): Observable<ArchivedProduct[]> {
    return this.http
      .get<ArchivedProduct[]>(`${this.catalog}/products/archived`)
      .pipe(catchError(catalogError));
  }

  categories(): Observable<AdminCategory[]> {
    return this.http
      .get<AdminCategory[]>(`${this.catalog}/categories`)
      .pipe(catchError(catalogError));
  }

  brands(): Observable<AdminBrand[]> {
    return this.http.get<AdminBrand[]>(`${this.catalog}/brands`).pipe(catchError(brandError));
  }

  createBrand(brand: NewBrand): Observable<AdminBrand> {
    return this.http.post<AdminBrand>(`${this.catalog}/brands`, brand).pipe(catchError(brandError));
  }

  updateBrand(slug: string, brand: NewBrand): Observable<AdminBrand> {
    return this.http
      .put<AdminBrand>(`${this.catalog}/brands/${encodeURIComponent(slug)}`, brand)
      .pipe(catchError(brandError));
  }

  setBrandLogo(slug: string, logo: Blob): Observable<AdminBrand> {
    return this.http
      .put<AdminBrand>(`${this.catalog}/brands/${encodeURIComponent(slug)}/logo`, logo, {
        headers: { 'Content-Type': logo.type || 'application/octet-stream' },
      })
      .pipe(catchError(logoError));
  }

  removeBrandLogo(slug: string): Observable<AdminBrand> {
    return this.http
      .delete<AdminBrand>(`${this.catalog}/brands/${encodeURIComponent(slug)}/logo`)
      .pipe(catchError(logoError));
  }

  currentPrice(variantId: string): Observable<number | null> {
    return this.priceHistory(variantId).pipe(
      map((history) => history.find((entry) => !entry.validTo)?.amountHt ?? null),
    );
  }

  priceHistory(variantId: string): Observable<PriceHistoryEntry[]> {
    return this.http
      .get<PriceHistoryEntry[]>(`${this.pricing}/prices/${encodeURIComponent(variantId)}/history`)
      .pipe(catchError(pricingError));
  }

  setPrice(variantId: string, amountHt: number): Observable<VariantPrice> {
    return this.http
      .put<VariantPrice>(`${this.pricing}/prices/${encodeURIComponent(variantId)}`, { amountHt })
      .pipe(catchError(pricingError));
  }

  stock(variantId: string): Observable<StockView> {
    return this.http
      .get<StockView>(`${this.inventory}/stock/${encodeURIComponent(variantId)}`)
      .pipe(catchError(stockError));
  }

  setStock(variantId: string, warehouses: WarehouseStockInput[]): Observable<StockView> {
    return this.http
      .put<StockView>(`${this.inventory}/stock/${encodeURIComponent(variantId)}`, { warehouses })
      .pipe(catchError(stockError));
  }

  setAverageDelay(variantIds: string[], days: number | null): Observable<void> {
    return this.http
      .put<unknown>(`${this.inventory}/supply`, {
        variantIds: variantIds.map(Number),
        averageDelayDays: days,
      })
      .pipe(
        map(() => undefined),
        catchError(stockError),
      );
  }

  warehouses(): Observable<AdminWarehouse[]> {
    return this.http.get<AdminWarehouse[]>(`${this.inventory}/warehouses`).pipe(catchError(warehouseError));
  }

  createWarehouse(warehouse: WarehouseInput): Observable<AdminWarehouse> {
    return this.http
      .post<AdminWarehouse>(`${this.inventory}/warehouses`, warehouse)
      .pipe(catchError(warehouseError));
  }

  updateWarehouse(code: string, warehouse: WarehouseInput): Observable<AdminWarehouse> {
    return this.http
      .put<AdminWarehouse>(`${this.inventory}/warehouses/${encodeURIComponent(code)}`, warehouse)
      .pipe(catchError(warehouseError));
  }

  deleteWarehouse(code: string): Observable<void> {
    return this.http.delete<unknown>(`${this.inventory}/warehouses/${encodeURIComponent(code)}`).pipe(
      map(() => undefined),
      catchError(warehouseError),
    );
  }
}
