import { computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { AuthService } from './auth-service';
import { VisitorGate } from './visitor-gate';

class FakeAuth {
  readonly user = signal<{ id: string } | null>(null);
  readonly isAuthenticated = computed(() => this.user() !== null);
}

describe('VisitorGate', () => {
  let auth: FakeAuth;
  let router: Router;
  let gate: VisitorGate;

  beforeEach(() => {
    auth = new FakeAuth();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: AuthService, useValue: auth }],
    });
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/produit/acetonitrile-hplc');
    gate = TestBed.inject(VisitorGate);
  });

  it('un visiteur est mené à la connexion, qui le ramènera sur la fiche', () => {
    expect(gate.allow()).toBe(false);
    expect(router.navigate).toHaveBeenCalledWith(['/connexion'], {
      queryParams: { suite: '/produit/acetonitrile-hplc' },
    });
  });

  it('un client connecté poursuit son action', () => {
    auth.user.set({ id: 'u1' });

    expect(gate.allow()).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
  });
});
