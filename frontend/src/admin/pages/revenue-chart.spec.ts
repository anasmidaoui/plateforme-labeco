import {
  MonthRevenue,
  SERIES_COLORS,
  axisLabel,
  columnDescription,
  niceScale,
  revenueColumns,
  revenueMix,
  shares,
  shortAmount,
} from './revenue-chart';

/** Espace insécable, entre un nombre et son unité. */
const NB = ' ';

const month = (key: string, consumables: number, equipment: number, orders: number): MonthRevenue => ({
  key,
  label: key.slice(5),
  longLabel: key,
  consumables,
  equipment,
  orders,
});

describe('Graphique du chiffre d’affaires', () => {
  describe('échelle', () => {
    it('arrondit le haut de l’axe au-dessus du mois le plus fort, en quatre intervalles ronds', () => {
      expect(niceScale(64_448)).toEqual({ max: 80_000, ticks: [0, 20_000, 40_000, 60_000, 80_000] });
    });

    it('prend un pas de 2,5 quand il colle mieux à la valeur', () => {
      expect(niceScale(9_000)).toEqual({ max: 10_000, ticks: [0, 2_500, 5_000, 7_500, 10_000] });
    });

    it('s’arrête pile sur un mois le plus fort déjà rond', () => {
      expect(niceScale(8_000).max).toBe(8_000);
    });

    it('reste neutre sans chiffre d’affaires', () => {
      expect(niceScale(0)).toEqual({ max: 1, ticks: [0] });
    });
  });

  describe('libellés', () => {
    it('écrit tout l’axe en milliers dès qu’il atteint 10 000', () => {
      expect(axisLabel(20_000, 80_000)).toBe(`20${NB}k`);
      expect(axisLabel(62_500, 100_000)).toBe(`62,5${NB}k`);
      expect(axisLabel(5_000, 10_000)).toBe(`5${NB}k`);
      expect(axisLabel(0, 80_000)).toBe('0');
    });

    it('écrit en entier un axe qui reste sous 10 000, en millions au-delà d’un million', () => {
      expect(axisLabel(2_500, 7_500)).toBe(`2${NB}500`);
      expect(axisLabel(1_200_000, 2_000_000)).toBe(`1,2${NB}M`);
    });

    it('abrège le montant écrit sur la colonne du mois le plus fort', () => {
      expect(shortAmount(64_448)).toBe(`64,4${NB}k`);
      expect(shortAmount(8_450)).toBe(`8${NB}450`);
    });
  });

  describe('parts des familles', () => {
    it('font 100 % ensemble, même quand l’arrondi tombe sur une demie', () => {
      expect(shares(66.5, 33.5)).toEqual({ consumables: `66${NB}%`, equipment: `34${NB}%` });
      expect(shares(92, 8)).toEqual({ consumables: `92${NB}%`, equipment: `8${NB}%` });
    });

    it('ne disent jamais 0 % d’une famille qui a vendu', () => {
      expect(shares(999.5, 0.5)).toEqual({ consumables: `>${NB}99${NB}%`, equipment: `<${NB}1${NB}%` });
      expect(shares(100, 0)).toEqual({ consumables: `100${NB}%`, equipment: `0${NB}%` });
    });
  });

  describe('colonnes', () => {
    const months = [month('2026-09', 0, 0, 0), month('2026-10', 12_000, 0, 2), month('2026-11', 60_000, 4_448, 3)];
    const columns = revenueColumns(months, niceScale(64_448));

    it('empile consommables puis équipements, seul le morceau du haut est arrondi', () => {
      expect(columns[2].segments).toEqual([
        { series: 'consumables', value: 60_000, color: SERIES_COLORS.consumables, top: false },
        { series: 'equipment', value: 4_448, color: SERIES_COLORS.equipment, top: true },
      ]);
      expect(columns[1].segments).toEqual([
        { series: 'consumables', value: 12_000, color: SERIES_COLORS.consumables, top: true },
      ]);
    });

    it('ne dessine rien pour un mois sans commande', () => {
      expect(columns[0].segments).toEqual([]);
      expect(columns[0].heightPct).toBe(0);
    });

    it('mesure chaque colonne sur l’échelle et marque le mois le plus fort et le mois en cours', () => {
      expect(columns[2].heightPct).toBeCloseTo(80.56, 2);
      expect(columns.map((column) => column.peak)).toEqual([false, false, true]);
      expect(columns.map((column) => column.current)).toEqual([false, false, true]);
    });

    it('décrit chaque mois aux lecteurs d’écran', () => {
      expect(columnDescription(columns[0])).toBe('2026-09 : aucune commande');
      expect(columnDescription(columns[2])).toBe(
        `2026-11 (mois en cours) : 64${NB}448 DH HT, dont consommables et réactifs 60${NB}000 (93${NB}%) `
          + `et équipements et mobilier 4${NB}448 (7${NB}%) ; 3 commande(s)`,
      );
    });

    it('totalise les douze mois et leur mix', () => {
      expect(revenueMix(months)).toEqual({
        total: 76_448,
        orders: 5,
        consumables: 72_000,
        equipment: 4_448,
        shares: { consumables: `94${NB}%`, equipment: `6${NB}%` },
      });
    });
  });
});
