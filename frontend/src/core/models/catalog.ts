/** Disponibilité telle qu'affichée par les pastilles de stock des maquettes. */
export type StockStatus = 'in-stock' | 'low-stock' | 'out-of-stock' | 'on-order';

/** Pictogrammes de danger SGH portés par les réactifs chimiques. */
export type HazardClass =
  | 'inflammable'
  | 'toxique'
  | 'corrosif'
  | 'irritant'
  | 'comburant'
  | 'environnement';

export interface PriceTier {
  /** Quantité à partir de laquelle le prix unitaire s'applique. */
  minQty: number;
  /** Prix unitaire HT en dirhams. */
  unitPrice: number;
}

export interface SpecItem {
  label: string;
  value: string;
  /** Les valeurs techniques (CAS, lot, formule) sont affichées en monospace. */
  mono?: boolean;
}

export interface ProductDocument {
  type: 'FDS' | 'CoA' | 'Fiche technique' | 'Certificat' | 'Notice';
  label: string;
  /** Poids indicatif affiché à côté du lien de téléchargement. */
  size: string;
}

export interface Product {
  id: string;
  /** Référence catalogue (affichée en monospace partout). */
  ref: string;
  slug: string;
  name: string;
  shortName: string;
  brand: string;
  categoryId: string;
  subCategory: string;
  /** Numéro CAS pour les produits chimiques uniquement. */
  cas?: string;
  formula?: string;
  /** Pureté / grade analytique, ex. « ≥99.9% (GC) ». */
  purity?: string;
  molarMass?: string;
  packaging: string;
  unit: string;
  /** Prix unitaire HT en DH pour la quantité de base. */
  price: number;
  priceTiers: PriceTier[];
  stockStatus: StockStatus;
  stockQty: number;
  /** Délai de livraison affiché sur la pastille, ex. « 48h ». */
  leadTime: string;
  rating: number;
  reviewCount: number;
  image: string;
  imageAlt: string;
  /** Vues complémentaires affichées en vignettes sur la fiche produit. */
  gallery: { src: string; label: string }[];
  hazards: HazardClass[];
  /** Chaîne du froid : température de conservation, ex. « 2–8 °C ». */
  coldChain?: string;
  highlights: string[];
  specs: SpecItem[];
  documents: ProductDocument[];
  description: string;
  /** Mots-clés utilisés par la recherche (molécule, synonymes, usages). */
  keywords: string[];
  isNew?: boolean;
  isPromo?: boolean;
}

/** Sous-catégorie d'une division, avec son nombre de produits. */
export interface SubCategory {
  slug: string;
  name: string;
  count: number;
}

export interface Category {
  id: string;
  slug: string;
  name: string;
  /** Renseigné par l'API ; absent des données de démonstration. */
  subcategories?: SubCategory[];
  /** Nom de l'icône Material Symbols affichée sur la carte de division. */
  icon: string;
  /** Les trois puces listées sous chaque division sur l'accueil. */
  bullets: string[];
  description: string;
  productCount: number;
}

export interface QuickAccessItem {
  label: string;
  detail: string;
  image: string;
  imageAlt: string;
  query: string;
}

/** Filtres du catalogue et de la page de résultats. */
export interface CatalogFilters {
  query: string;
  categoryIds: string[];
  brands: string[];
  stockOnly: boolean;
  hazards: HazardClass[];
  minPrice: number | null;
  maxPrice: number | null;
}

export type CatalogSort =
  | 'pertinence'
  | 'prix-croissant'
  | 'prix-decroissant'
  | 'nouveautes'
  | 'notes';

/**
 * Disponible immédiatement : en stock ou stock limité. « Sur commande » n'en
 * fait pas partie — c'est le cas de la plupart du catalogue réel.
 */
export const isAvailableNow = (status: StockStatus): boolean =>
  status === 'in-stock' || status === 'low-stock';

export const EMPTY_FILTERS: CatalogFilters = {
  query: '',
  categoryIds: [],
  brands: [],
  stockOnly: false,
  hazards: [],
  minPrice: null,
  maxPrice: null,
};

/** Libellés et couleurs des pastilles de disponibilité. */
export const STOCK_LABELS: Record<StockStatus, string> = {
  'in-stock': 'En stock',
  'low-stock': 'Stock limité',
  'out-of-stock': 'Rupture',
  'on-order': 'Sur commande',
};
