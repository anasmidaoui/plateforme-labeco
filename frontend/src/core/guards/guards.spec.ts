import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { AuthApi } from '../api/auth-api';
import { MockAuthApi } from '../api/auth-api.mock';
import { AuthSpace } from '../models/user';
import { AUTH_SPACE, AuthService } from '../services/auth-service';
import { adminGuard } from './admin-guard';
import { authGuard } from './auth-guard';

/** Exécute un guard dans le contexte d'injection, comme le fait le routeur. */
const run = (guard: typeof authGuard, url = '/compte'): boolean | UrlTree =>
  TestBed.runInInjectionContext(
    () => guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot) as boolean | UrlTree,
  );

/** Configure le site (boutique ou console) et renvoie son AuthService. */
const site = (space: AuthSpace): AuthService => {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: AuthApi, useClass: MockAuthApi },
      { provide: AUTH_SPACE, useValue: space },
    ],
  });
  return TestBed.inject(AuthService);
};

const login = (auth: AuthService, email: string) =>
  firstValueFrom(auth.login({ email, password: 'labeco' }));

describe('Boutique : authGuard', () => {
  let auth: AuthService;

  beforeEach(() => {
    localStorage.clear();
    auth = site('boutique');
  });

  it('renvoie vers la connexion en conservant la cible', () => {
    const result = run(authGuard, '/compte');
    expect(result).toBeInstanceOf(UrlTree);
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/connexion?suite=%2Fcompte');
  });

  it('laisse passer un client connecté', async () => {
    await login(auth, 'client@labeco.ma');
    expect(run(authGuard)).toBe(true);
  });
});

describe('Console : adminGuard', () => {
  let auth: AuthService;

  beforeEach(() => {
    localStorage.clear();
    auth = site('console');
  });

  it('laisse passer un administrateur', async () => {
    await login(auth, 'admin@labeco.ma');
    expect(run(adminGuard, '/commandes')).toBe(true);
  });

  it('renvoie un visiteur vers la connexion de la console, cible gardée', () => {
    const result = run(adminGuard, '/commandes');
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/connexion?suite=%2Fcommandes');
  });
});

describe('AuthService', () => {
  beforeEach(() => localStorage.clear());

  it('refuse des identifiants incorrects', async () => {
    const auth = site('boutique');
    await expect(
      firstValueFrom(auth.login({ email: 'client@labeco.ma', password: 'mauvais' })),
    ).rejects.toThrow(/Identifiants incorrects/);
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('ouvre une session, expose les initiales puis la ferme', async () => {
    const auth = site('boutique');
    await login(auth, 'client@labeco.ma');
    expect(auth.isAuthenticated()).toBe(true);
    expect(auth.isAdmin()).toBe(false);
    expect(auth.initials()).toBe('SE');
    expect(auth.token()).toBeTruthy();

    auth.logout();
    expect(auth.isAuthenticated()).toBe(false);
    expect(auth.token()).toBeNull();
  });

  it('la boutique n’ouvre pas de session administrateur', async () => {
    const auth = site('boutique');
    await expect(login(auth, 'admin@labeco.ma')).rejects.toThrow(/console/);
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('la console n’ouvre pas de session client', async () => {
    const auth = site('console');
    await expect(login(auth, 'client@labeco.ma')).rejects.toThrow(/réservée au personnel/);
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('la console reconnaît l’administrateur', async () => {
    const auth = site('console');
    await login(auth, 'admin@labeco.ma');
    expect(auth.isAdmin()).toBe(true);
    expect(localStorage.getItem('labeco.console.session.v1')).toBeTruthy();
    expect(localStorage.getItem('labeco.session.v2')).toBeNull();
  });

  it('la boutique ignore une session administrateur restée dans le navigateur', () => {
    // Session d'avant la séparation : la boutique stockait aussi les admins.
    localStorage.setItem(
      'labeco.session.v2',
      JSON.stringify({
        token: 'jeton',
        expiresAt: Date.now() + 3_600_000,
        user: { id: 'u1', firstName: 'Yassine', lastName: 'Benali', role: 'admin' },
      }),
    );
    expect(site('boutique').isAuthenticated()).toBe(false);
  });
});
