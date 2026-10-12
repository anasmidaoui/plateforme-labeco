import { describe, expect, it } from 'vitest';

import { Product } from '../../core/models/catalog';
import { matchesQuery, normalize, relevanceScore } from './product-match';

/** Produit minimal : seuls les champs interrogés par la recherche importent. */
function product(overrides: Partial<Product> = {}): Product {
  return {
    id: '1',
    ref: 'CHEM-ACN-025',
    slug: 'acetonitrile',
    name: 'Acétonitrile qualité gradient HPLC 2,5 L',
    shortName: 'Acétonitrile gradient HPLC',
    brand: 'LabEco',
    categoryId: 'reactifs',
    subCategory: 'Solvants',
    cas: '75-05-8',
    packaging: '2,5 L',
    unit: 'flacon',
    price: 420,
    priceTiers: [],
    stockStatus: 'in-stock',
    stockQty: 12,
    leadTime: '48h',
    rating: 5,
    reviewCount: 64,
    image: '',
    imageAlt: '',
    gallery: [],
    hazards: [],
    highlights: [],
    specs: [],
    documents: [],
    description: '',
    keywords: [],
    ...overrides,
  } as Product;
}

describe('normalize', () => {
  it('retire accents et casse', () => {
    expect(normalize('Acétonitrile')).toBe('acetonitrile');
    expect(normalize('  ÉTAGÈRES  ')).toBe('etageres');
  });

  it('tolère une valeur absente', () => {
    expect(normalize(undefined as unknown as string)).toBe('');
  });
});

describe('matchesQuery', () => {
  it('trouve sans accent un produit accentué', () => {
    expect(matchesQuery(product(), 'acetonitrile')).toBe(true);
  });

  it('trouve par référence, même partielle', () => {
    expect(matchesQuery(product(), 'CHEM-ACN')).toBe(true);
    expect(matchesQuery(product(), 'acn-025')).toBe(true);
  });

  it('trouve par numéro CAS', () => {
    expect(matchesQuery(product(), '75-05-8')).toBe(true);
  });

  it('trouve par marque', () => {
    expect(matchesQuery(product({ brand: 'Merck' }), 'merck')).toBe(true);
  });

  it('accepte les mots dans le désordre', () => {
    expect(matchesQuery(product(), 'hplc acetonitrile')).toBe(true);
    expect(matchesQuery(product({ name: 'Gants en nitrile bleu' }), 'gants nitrile')).toBe(true);
  });

  it('exige que TOUS les mots soient présents', () => {
    expect(matchesQuery(product(), 'acetonitrile methanol')).toBe(false);
  });

  it('ne filtre pas sur une requête trop courte', () => {
    expect(matchesQuery(product(), 'a')).toBe(true);
    expect(matchesQuery(product(), '')).toBe(true);
  });

  it('fonctionne sans keywords — le cas du catalogue réel', () => {
    // Les données importées n'ont pas de mots-clés éditoriaux : la recherche
    // ne doit pas en dépendre, sinon elle ne renvoie jamais rien.
    expect(matchesQuery(product({ keywords: [] }), 'gradient')).toBe(true);
  });
});

describe('relevanceScore', () => {
  it('place une référence exacte devant tout le reste', () => {
    const exact = relevanceScore(product(), 'CHEM-ACN-025');
    const partial = relevanceScore(product(), 'gradient');
    expect(exact).toBeGreaterThan(partial);
  });

  it('classe CAS exact, référence partielle, début de nom, puis marque', () => {
    const p = product();
    expect(relevanceScore(p, '75-05-8')).toBe(100);
    expect(relevanceScore(p, 'CHEM-ACN')).toBe(80);
    expect(relevanceScore(p, 'acetonitrile')).toBe(60);
    expect(relevanceScore(p, 'gradient')).toBe(40);
    expect(relevanceScore(p, 'labeco')).toBe(20);
  });

  it('rend zéro pour une requête vide', () => {
    expect(relevanceScore(product(), '')).toBe(0);
  });
});
