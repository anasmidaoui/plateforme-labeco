/**
 * Graphique « Évolution du CA et mix produits » du tableau de bord : une
 * colonne par mois, consommables en bas et équipements au-dessus, sur une
 * échelle aux graduations rondes. Fonctions pures, testées à part
 * (revenue-chart.spec.ts) ; le composant ne fait que les afficher.
 */

/**
 * Couleurs des deux familles, dans la gamme bleu / sarcelle de la console.
 * Vérifiées au validateur de palettes : contraste ≥ 3:1 sur fond blanc,
 * écart ΔE 19,6 en deutéranopie (≥ 8 exigé), 20,4 en vision normale (≥ 15).
 * Les anciennes (primary / tertiary-container) étaient trop sombres et
 * trop proches l'une de l'autre (ΔE 14,9).
 */
export const SERIES_COLORS = {
  consumables: '#2f63c8',
  equipment: '#00a3a3',
} as const;

export type Series = keyof typeof SERIES_COLORS;

export interface MonthRevenue {
  /** « 2026-11 » */
  key: string;
  /** « nov. », sous la colonne */
  label: string;
  /** « novembre 2026 », dans l'info-bulle et le tableau */
  longLabel: string;
  /** CA HT des équipements et du mobilier. */
  equipment: number;
  /** CA HT du reste : consommables, réactifs, sciences de la vie… */
  consumables: number;
  orders: number;
}

/** Échelle verticale : la graduation du haut, et toutes les graduations depuis 0. */
export interface Scale {
  max: number;
  ticks: number[];
}

/** Un morceau de colonne, du bas vers le haut ; une famille à 0 n'en a pas. */
export interface Segment {
  series: Series;
  value: number;
  color: string;
  /** Morceau du haut : seul à porter les coins arrondis. */
  top: boolean;
}

export interface Column extends MonthRevenue {
  total: number;
  /** Hauteur de la colonne, en % de l'échelle. */
  heightPct: number;
  segments: Segment[];
  /** Mois en cours, donc incomplet. */
  current: boolean;
  /** Mois le plus fort : le seul dont le montant est écrit sur la colonne. */
  peak: boolean;
  shares: Shares;
}

/** Parts des deux familles, prêtes à afficher : « 92 % », « < 1 % ». */
export interface Shares {
  consumables: string;
  equipment: string;
}

export interface Mix {
  total: number;
  orders: number;
  consumables: number;
  equipment: number;
  shares: Shares;
}

const NBSP = ' ';

/**
 * Graduations rondes (1, 2, 2,5 ou 5 × 10ⁿ), quatre intervalles environ ; la
 * plus haute couvre le mois le plus fort. Sans chiffre d'affaires, une échelle
 * neutre de 0 à 1.
 */
export function niceScale(peak: number, intervals = 4): Scale {
  if (!(peak > 0)) {
    return { max: 1, ticks: [0] };
  }
  const raw = peak / intervals;
  const magnitude = 10 ** Math.floor(Math.log10(raw));
  const step = [1, 2, 2.5, 5, 10].map((factor) => factor * magnitude).find((candidate) => candidate >= raw)!;
  const steps = Math.ceil(peak / step - 1e-9);
  const ticks = Array.from({ length: steps + 1 }, (_, index) => round(index * step));
  return { max: ticks[ticks.length - 1], ticks };
}

/**
 * Graduation de l'axe, un seul style par axe : en entier si l'axe reste sous
 * 10 000 (« 2 500 »), en milliers au-delà (« 20 k », « 62,5 k »), en
 * millions à partir d'un million (« 1,2 M »).
 */
export function axisLabel(value: number, axisMax: number): string {
  if (value === 0) {
    return '0';
  }
  if (axisMax < 10_000) {
    return grouped(Math.round(value));
  }
  return axisMax < 1_000_000 ? `${decimal(value / 1000)}${NBSP}k` : `${decimal(value / 1_000_000)}${NBSP}M`;
}

/** Montant court écrit sur la colonne du mois le plus fort : « 64,4 k », ou « 8 450 » sous 10 000. */
export function shortAmount(value: number): string {
  return axisLabel(value, value);
}

/** Montant entier groupé par milliers : « 64 448 ». */
export function grouped(value: number): string {
  const sign = value < 0 ? '-' : '';
  return sign + String(Math.abs(Math.round(value))).replace(/\B(?=(\d{3})+(?!\d))/g, NBSP);
}

/**
 * Parts des deux familles, arrondies pour faire 100 % ensemble ; une part
 * non nulle mais minuscule s'écrit « < 1 % », jamais « 0 % ».
 */
export function shares(consumables: number, equipment: number): Shares {
  const total = consumables + equipment;
  if (total <= 0) {
    return { consumables: `0${NBSP}%`, equipment: `0${NBSP}%` };
  }
  const equipmentPct = (equipment / total) * 100;
  if (equipmentPct < 1 || equipmentPct > 99) {
    return { consumables: percent(100 - equipmentPct), equipment: percent(equipmentPct) };
  }
  const rounded = Math.round(equipmentPct);
  return { consumables: `${100 - rounded}${NBSP}%`, equipment: `${rounded}${NBSP}%` };
}

/** Les colonnes du graphique, dans l'ordre des mois ; le dernier est le mois en cours. */
export function revenueColumns(months: MonthRevenue[], scale: Scale): Column[] {
  const totals = months.map((month) => month.consumables + month.equipment);
  const peakValue = Math.max(0, ...totals);
  const peakIndex = peakValue > 0 ? totals.indexOf(peakValue) : -1;
  return months.map((month, index) => {
    const total = totals[index];
    const parts: Omit<Segment, 'top'>[] = [];
    if (month.consumables > 0) {
      parts.push({ series: 'consumables', value: month.consumables, color: SERIES_COLORS.consumables });
    }
    if (month.equipment > 0) {
      parts.push({ series: 'equipment', value: month.equipment, color: SERIES_COLORS.equipment });
    }
    return {
      ...month,
      total,
      heightPct: Math.min(100, (total / scale.max) * 100),
      segments: parts.map((part, at) => ({ ...part, top: at === parts.length - 1 })),
      current: index === months.length - 1,
      peak: index === peakIndex,
      shares: shares(month.consumables, month.equipment),
    };
  });
}

/** Totaux et mix des douze mois. */
export function revenueMix(months: MonthRevenue[]): Mix {
  const consumables = months.reduce((sum, month) => sum + month.consumables, 0);
  const equipment = months.reduce((sum, month) => sum + month.equipment, 0);
  return {
    total: consumables + equipment,
    orders: months.reduce((sum, month) => sum + month.orders, 0),
    consumables,
    equipment,
    shares: shares(consumables, equipment),
  };
}

/** Ce que lit un lecteur d'écran sur une colonne : le mois, puis chaque valeur. */
export function columnDescription(column: Column): string {
  const month = column.current ? `${column.longLabel} (mois en cours)` : column.longLabel;
  if (column.total === 0) {
    return `${month} : aucune commande`;
  }
  return `${month} : ${grouped(column.total)} DH HT, dont consommables et réactifs ${grouped(column.consumables)} `
    + `(${column.shares.consumables}) et équipements et mobilier ${grouped(column.equipment)} `
    + `(${column.shares.equipment}) ; ${column.orders} commande(s)`;
}

function percent(value: number): string {
  if (value <= 0) {
    return `0${NBSP}%`;
  }
  if (value < 1) {
    return `<${NBSP}1${NBSP}%`;
  }
  if (value >= 100) {
    return `100${NBSP}%`;
  }
  return value > 99 ? `>${NBSP}99${NBSP}%` : `${Math.round(value)}${NBSP}%`;
}

/** Une décimale au plus, virgule française : 62.5 → « 62,5 », 20 → « 20 ». */
function decimal(value: number): string {
  const rounded = Math.round(value * 10) / 10;
  return (Number.isInteger(rounded) ? String(rounded) : rounded.toFixed(1)).replace('.', ',');
}

/** Écarte les restes binaires des multiplications (2,5 × 0,1…). */
function round(value: number): number {
  return Math.round(value * 1e6) / 1e6;
}
