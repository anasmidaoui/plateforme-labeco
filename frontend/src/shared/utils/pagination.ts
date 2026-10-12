/** Marqueur de troncature dans une barre de pagination. */
export const ELLIPSIS = '…' as const;

export type PageItem = number | typeof ELLIPSIS;

/**
 * Numéros de page à afficher, tronqués par des points de suspension.
 *
 * Sans troncature, un catalogue de 430 pages produit 430 boutons sur une
 * ligne : illisible et impossible à cliquer. On conserve la première page, la
 * dernière, et une fenêtre autour de la page courante.
 *
 *     paginationWindow(430, 39)  ->  [1, '…', 37, 38, 39, 40, 41, '…', 430]
 *     paginationWindow(5, 2)     ->  [1, 2, 3, 4, 5]
 *
 * @param total   nombre total de pages
 * @param current page courante, à partir de 1
 * @param window  pages affichées de part et d'autre de la page courante
 */
export function paginationWindow(total: number, current: number, window = 2): PageItem[] {
  if (!Number.isFinite(total) || total <= 0) {
    return [];
  }

  const page = Math.min(Math.max(1, Math.trunc(current) || 1), total);

  // En deçà de ce seuil, tout tient sans troncature — et tronquer coûterait
  // plus de place (les « … ») que les numéros économisés.
  const compactMax = 2 * window + 3;
  if (total <= compactMax) {
    return Array.from({ length: total }, (_, index) => index + 1);
  }

  const first = Math.max(2, page - window);
  const last = Math.min(total - 1, page + window);

  const items: PageItem[] = [1];
  if (first > 2) {
    items.push(ELLIPSIS);
  }
  for (let p = first; p <= last; p++) {
    items.push(p);
  }
  if (last < total - 1) {
    items.push(ELLIPSIS);
  }
  items.push(total);
  return items;
}
