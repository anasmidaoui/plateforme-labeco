import { TestBed } from '@angular/core/testing';

import { StockStatus } from '../../core/models/catalog';
import { StockBadge } from './stock-badge';

describe('StockBadge', () => {
  function render(status: StockStatus, leadTime: string): string {
    const fixture = TestBed.createComponent(StockBadge);
    fixture.componentRef.setInput('status', status);
    fixture.componentRef.setInput('leadTime', leadTime);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent?.trim() ?? '';
  }

  it('affiche le délai moyen réglé dans la console', () => {
    expect(render('average-delay', '5 j')).toBe('Délai moyen : 5 j');
  });

  it('garde les autres pastilles', () => {
    expect(render('in-stock', '48h')).toBe('En stock (48h)');
    expect(render('on-order', '48h')).toBe('Sur commande (48h)');
    expect(render('out-of-stock', '48h')).toBe('Rupture usine');
  });
});
