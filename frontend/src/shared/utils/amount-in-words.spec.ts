import { dirhamsInWords, integerInWords } from './amount-in-words';

describe('integerInWords', () => {
  it('écrit les nombres simples et les dizaines', () => {
    expect(integerInWords(0)).toBe('zéro');
    expect(integerInWords(16)).toBe('seize');
    expect(integerInWords(17)).toBe('dix-sept');
    expect(integerInWords(21)).toBe('vingt et un');
    expect(integerInWords(22)).toBe('vingt-deux');
  });

  it('suit les règles de soixante-dix et quatre-vingts', () => {
    expect(integerInWords(70)).toBe('soixante-dix');
    expect(integerInWords(71)).toBe('soixante et onze');
    expect(integerInWords(80)).toBe('quatre-vingts');
    expect(integerInWords(81)).toBe('quatre-vingt-un');
    expect(integerInWords(91)).toBe('quatre-vingt-onze');
    expect(integerInWords(99)).toBe('quatre-vingt-dix-neuf');
  });

  it('accorde cent et quatre-vingts seulement en fin de nombre', () => {
    expect(integerInWords(100)).toBe('cent');
    expect(integerInWords(200)).toBe('deux cents');
    expect(integerInWords(201)).toBe('deux cent un');
    expect(integerInWords(80_000)).toBe('quatre-vingt mille');
    expect(integerInWords(200_000)).toBe('deux cent mille');
  });

  it('écrit mille sans « un » et accorde million', () => {
    expect(integerInWords(1_000)).toBe('mille');
    expect(integerInWords(7_004)).toBe('sept mille quatre');
    expect(integerInWords(22_680)).toBe('vingt-deux mille six cent quatre-vingts');
    expect(integerInWords(1_000_000)).toBe('un million');
    expect(integerInWords(2_500_000)).toBe('deux millions cinq cent mille');
  });
});

describe('dirhamsInWords', () => {
  it('écrit dirhams et centimes', () => {
    expect(dirhamsInWords(7004.16)).toBe('sept mille quatre dirhams et seize centimes');
    expect(dirhamsInWords(1)).toBe('un dirham');
    expect(dirhamsInWords(1356)).toBe('mille trois cent cinquante-six dirhams');
    expect(dirhamsInWords(0.01)).toBe('zéro dirham et un centime');
  });
});
