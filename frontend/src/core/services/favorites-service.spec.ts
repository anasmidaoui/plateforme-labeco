import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, firstValueFrom, of, throwError } from 'rxjs';

import { AuthApi } from '../api/auth-api';
import { MockAuthApi } from '../api/auth-api.mock';
import { FavoritesApi } from '../api/favorites-api';
import { Product } from '../models/catalog';
import { AuthService } from './auth-service';
import { FavoritesService } from './favorites-service';

class FakeFavoritesApi extends FavoritesApi {
  stored = ['111'];
  failNext = false;

  list(): Observable<string[]> {
    return of([...this.stored]);
  }

  add(productId: string): Observable<void> {
    if (this.failNext) {
      return throwError(() => new Error('503'));
    }
    this.stored = [productId, ...this.stored];
    return of(undefined);
  }

  remove(productId: string): Observable<void> {
    this.stored = this.stored.filter((id) => id !== productId);
    return of(undefined);
  }
}

const product = (id: string): Product => ({ id }) as Product;

describe('FavoritesService', () => {
  let favorites: FavoritesService;
  let auth: AuthService;
  let api: FakeFavoritesApi;
  let router: Router;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AuthApi, useClass: MockAuthApi },
        { provide: FavoritesApi, useClass: FakeFavoritesApi },
      ],
    });
    favorites = TestBed.inject(FavoritesService);
    auth = TestBed.inject(AuthService);
    api = TestBed.inject(FavoritesApi) as FakeFavoritesApi;
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
  });

  const login = async () => {
    await firstValueFrom(auth.login({ email: 'client@labeco.ma', password: 'labeco' }));
    TestBed.tick();
  };

  it('charge les favoris à la connexion et les vide à la déconnexion', async () => {
    expect(favorites.count()).toBe(0);

    await login();
    expect(favorites.ids()).toEqual(['111']);

    auth.logout();
    TestBed.tick();
    expect(favorites.count()).toBe(0);
  });

  it('ajoute puis retire un produit', async () => {
    await login();

    favorites.toggle(product('222'));
    expect(favorites.has('222')).toBe(true);
    expect(api.stored).toContain('222');

    favorites.toggle(product('222'));
    expect(favorites.has('222')).toBe(false);
    expect(api.stored).not.toContain('222');
  });

  it('revient en arrière si le serveur refuse l’ajout', async () => {
    await login();
    api.failNext = true;

    favorites.toggle(product('333'));

    expect(favorites.has('333')).toBe(false);
    expect(favorites.ids()).toEqual(['111']);
  });

  it('sans session, mène à la connexion', () => {
    favorites.toggle(product('222'));

    expect(router.navigate).toHaveBeenCalledWith(['/connexion'], { queryParams: { suite: '/' } });
    expect(api.stored).toEqual(['111']);
  });
});
