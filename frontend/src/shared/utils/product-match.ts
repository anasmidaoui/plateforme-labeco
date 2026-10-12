import { Product } from '../../core/models/catalog';

/** Retire accents et casse : « acétonitrile » doit répondre à « acetonitrile ». */
export const normalize = (value: string): string =>
  (value ?? '')
    .toLowerCase()
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .trim();

/**
 * Champs interrogés par la recherche, du plus au moins déterminant.
 *
 * Auparavant seul `keywords` était consulté. Ce champ n'existe que dans les
 * données de démonstration, où il était écrit à la main : contre le catalogue
 * réel, toute recherche renvoyait zéro résultat. On interroge donc ce qu'un
 * acheteur saisit réellement — une référence, un nom, un numéro CAS, une marque.
 */
function haystack(product: Product): string {
  return normalize(
    [
      product.ref,
      product.name,
      product.shortName,
      product.cas ?? '',
      product.formula ?? '',
      product.brand,
      product.subCategory,
      product.packaging,
      ...(product.keywords ?? []),
    ].join(' '),
  );
}

/**
 * Un produit répond-il à la requête ?
 *
 * Tous les mots de la requête doivent être présents, dans n'importe quel
 * ordre : « gants nitrile » trouve « Gants en nitrile bleu », ce qu'une
 * comparaison de chaîne entière manquerait.
 */
export function matchesQuery(product: Product, query: string): boolean {
  const needle = normalize(query);
  if (needle.length < 2) {
    return true;
  }
  const text = haystack(product);
  return needle.split(/\s+/).every((word) => text.includes(word));
}

/**
 * Score de pertinence, du plus fort au plus faible.
 *
 * Une référence saisie exactement doit remonter en tête ; un mot trouvé au
 * milieu d'une description compte beaucoup moins.
 */
export function relevanceScore(product: Product, query: string): number {
  const needle = normalize(query);
  if (!needle) {
    return 0;
  }
  const ref = normalize(product.ref);
  const name = normalize(product.name);
  const cas = normalize(product.cas ?? '');

  if (ref === needle || cas === needle) {
    return 100;
  }
  if (ref.includes(needle) || cas.includes(needle)) {
    return 80;
  }
  if (name.startsWith(needle)) {
    return 60;
  }
  if (name.includes(needle)) {
    return 40;
  }
  if (normalize(product.brand).includes(needle)) {
    return 20;
  }
  return 10;
}
