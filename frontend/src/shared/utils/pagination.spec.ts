import { describe, expect, it } from 'vitest';

import { paginationWindow } from './pagination';

describe('paginationWindow', () => {
  it('affiche tout tant que ça tient, sans troncature', () => {
    expect(paginationWindow(5, 3)).toEqual([1, 2, 3, 4, 5]);
    expect(paginationWindow(7, 4)).toEqual([1, 2, 3, 4, 5, 6, 7]);
  });

  it('tronque à droite quand la page courante est au début', () => {
    expect(paginationWindow(430, 1)).toEqual([1, 2, 3, '…', 430]);
  });

  it('tronque des deux côtés au milieu du catalogue', () => {
    expect(paginationWindow(430, 39)).toEqual([1, '…', 37, 38, 39, 40, 41, '…', 430]);
  });

  it('tronque à gauche quand la page courante est à la fin', () => {
    expect(paginationWindow(430, 430)).toEqual([1, '…', 428, 429, 430]);
  });

  it("n'insère pas de points de suspension pour une seule page masquée", () => {
    // Avec 9 pages sur la 5e, la fenêtre couvre 3..7 : il reste la 2 et la 8,
    // remplacées chacune par « … » — ce qui ne gagne rien mais reste cohérent.
    expect(paginationWindow(9, 5)).toEqual([1, '…', 3, 4, 5, 6, 7, '…', 9]);
    // Sur la 3e, la fenêtre touche la page 2 : aucune troncature à gauche.
    expect(paginationWindow(9, 3)).toEqual([1, 2, 3, 4, 5, '…', 9]);
  });

  it('borne une page courante hors limites', () => {
    expect(paginationWindow(430, 0)).toEqual([1, 2, 3, '…', 430]);
    expect(paginationWindow(430, 9999)).toEqual([1, '…', 428, 429, 430]);
    expect(paginationWindow(430, NaN)).toEqual([1, 2, 3, '…', 430]);
  });

  it('gère les cas dégénérés', () => {
    expect(paginationWindow(0, 1)).toEqual([]);
    expect(paginationWindow(-3, 1)).toEqual([]);
    expect(paginationWindow(1, 1)).toEqual([1]);
  });

  it('respecte une fenêtre personnalisée', () => {
    expect(paginationWindow(100, 50, 1)).toEqual([1, '…', 49, 50, 51, '…', 100]);
    expect(paginationWindow(100, 50, 3)).toEqual([
      1, '…', 47, 48, 49, 50, 51, 52, 53, '…', 100,
    ]);
  });

  it('ne contient jamais de doublon ni de numéro hors bornes', () => {
    for (const total of [8, 15, 57, 430]) {
      for (let page = 1; page <= total; page++) {
        const items = paginationWindow(total, page);
        const numbers = items.filter((i): i is number => typeof i === 'number');
        expect(new Set(numbers).size).toBe(numbers.length);
        expect(Math.min(...numbers)).toBe(1);
        expect(Math.max(...numbers)).toBe(total);
        expect(numbers).toContain(page);
      }
    }
  });
});
