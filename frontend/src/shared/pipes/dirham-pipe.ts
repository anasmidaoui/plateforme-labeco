import { Pipe, PipeTransform } from '@angular/core';

/**
 * Formate un montant en dirhams comme dans les maquettes : séparateur de
 * milliers par une espace et virgule décimale.
 *
 * Le formatage est fait à la main plutôt qu'avec `Intl` : selon l'ICU
 * embarquée, la locale `fr-MA` groupe les milliers avec un point
 * (« 1.450 »), ce qui ne correspond pas à la charte.
 *
 * `1450 | dh` → « 1 450 » · `1450 | dh:'exact'` → « 1 450,00 »
 */
@Pipe({ name: 'dh' })
export class DirhamPipe implements PipeTransform {
  transform(value: number | null | undefined, mode: 'auto' | 'exact' | 'entier' = 'auto'): string {
    if (value === null || value === undefined || Number.isNaN(value)) {
      return '—';
    }

    const decimals = mode === 'exact' ? 2 : mode === 'entier' ? 0 : Number.isInteger(value) ? 0 : 2;
    const fixed = Math.abs(value).toFixed(decimals);
    const [whole, fraction] = fixed.split('.');
    const grouped = whole.replace(/\B(?=(\d{3})+(?!\d))/g, ' ');
    const sign = value < 0 ? '-' : '';

    return fraction ? `${sign}${grouped},${fraction}` : `${sign}${grouped}`;
  }
}
