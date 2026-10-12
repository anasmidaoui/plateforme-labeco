/**
 * Montant écrit en toutes lettres, pour la mention d'usage au bas des factures
 * marocaines : « Arrêtée la présente facture à la somme de … ».
 *
 * Règles de l'orthographe traditionnelle : trait d'union sous cent
 * (« vingt-deux »), « et » pour 21, 31… 71 (« soixante et onze »), « quatre-
 * vingts » et « deux cents » prennent un s seulement en fin de nombre,
 * « mille » est invariable, « million » s'accorde.
 */

const UNITS = [
  'zéro',
  'un',
  'deux',
  'trois',
  'quatre',
  'cinq',
  'six',
  'sept',
  'huit',
  'neuf',
  'dix',
  'onze',
  'douze',
  'treize',
  'quatorze',
  'quinze',
  'seize',
  'dix-sept',
  'dix-huit',
  'dix-neuf',
];
const TENS = [
  '',
  '',
  'vingt',
  'trente',
  'quarante',
  'cinquante',
  'soixante',
  'soixante',
  'quatre-vingt',
  'quatre-vingt',
];

/** 0 à 99. `final` : le nombre se termine ici (accord de « quatre-vingts »). */
function belowHundred(n: number, final: boolean): string {
  if (n < 20) {
    return UNITS[n];
  }
  const tens = Math.floor(n / 10);
  let unit = n % 10;
  // 70-79 et 90-99 se construisent sur 60 et 80 : soixante-dix, quatre-vingt-onze.
  if (tens === 7 || tens === 9) {
    unit += 10;
  }
  if (unit === 0) {
    return tens === 8 && final ? 'quatre-vingts' : TENS[tens];
  }
  if ((unit === 1 || unit === 11) && tens !== 8 && tens !== 9) {
    return `${TENS[tens]} et ${UNITS[unit]}`;
  }
  return `${TENS[tens]}-${UNITS[unit]}`;
}

/** 0 à 999. */
function belowThousand(n: number, final: boolean): string {
  const hundreds = Math.floor(n / 100);
  const rest = n % 100;
  if (hundreds === 0) {
    return belowHundred(rest, final);
  }
  const head = hundreds === 1 ? 'cent' : `${UNITS[hundreds]} cent${rest === 0 && final ? 's' : ''}`;
  return rest === 0 ? head : `${head} ${belowHundred(rest, final)}`;
}

/** Entier positif en lettres, jusqu'aux milliards. */
export function integerInWords(value: number): string {
  let n = Math.floor(Math.abs(value));
  if (n === 0) {
    return 'zéro';
  }
  const parts: string[] = [];
  const scales: [number, string, boolean][] = [
    [1_000_000_000, 'milliard', true],
    [1_000_000, 'million', true],
    [1_000, 'mille', false],
  ];
  for (const [size, word, agrees] of scales) {
    const count = Math.floor(n / size);
    n %= size;
    if (count === 0) {
      continue;
    }
    if (word === 'mille') {
      // « mille », pas « un mille » ; et « deux cent mille » : cent ne s'accorde pas devant mille.
      parts.push(count === 1 ? 'mille' : `${belowThousand(count, false)} mille`);
    } else {
      parts.push(`${belowThousand(count, false)} ${word}${agrees && count > 1 ? 's' : ''}`);
    }
  }
  if (n > 0) {
    parts.push(belowThousand(n, true));
  }
  return parts.join(' ');
}

/** « sept mille quatre dirhams et seize centimes ». */
export function dirhamsInWords(amount: number): string {
  const cents = Math.round(Math.abs(amount) * 100);
  const dirhams = Math.floor(cents / 100);
  const rest = cents % 100;
  const main = `${integerInWords(dirhams)} dirham${dirhams > 1 ? 's' : ''}`;
  return rest === 0 ? main : `${main} et ${integerInWords(rest)} centime${rest > 1 ? 's' : ''}`;
}
