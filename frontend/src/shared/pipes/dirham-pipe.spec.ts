import { DirhamPipe } from './dirham-pipe';

describe('DirhamPipe', () => {
  const pipe = new DirhamPipe();

  it('sépare les milliers par une espace', () => {
    expect(pipe.transform(18900)).toBe('18 900');
  });

  it('masque les décimales inutiles et les affiche sinon', () => {
    expect(pipe.transform(420)).toBe('420');
    expect(pipe.transform(403.2)).toBe('403,20');
  });

  it('force deux décimales en mode exact', () => {
    expect(pipe.transform(1450, 'exact')).toBe('1 450,00');
  });

  it('arrondit à l’entier en mode entier', () => {
    expect(pipe.transform(1450.75, 'entier')).toBe('1 451');
  });

  it('affiche un tiret pour une valeur absente', () => {
    expect(pipe.transform(null)).toBe('—');
    expect(pipe.transform(undefined)).toBe('—');
  });
});
