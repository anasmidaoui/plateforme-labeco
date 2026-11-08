import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

/**
 * Favoris de l'utilisateur connecté (identity-service), par identifiant de
 * carte produit. Déclarée dans app.config, comme CartApi : sans elle (tests),
 * FavoritesService reste inerte.
 */
export abstract class FavoritesApi {
  /** @returns identifiants de produit, derniers ajouts d'abord */
  abstract list(): Observable<string[]>;
  abstract add(productId: string): Observable<void>;
  abstract remove(productId: string): Observable<void>;
}

@Injectable()
export class HttpFavoritesApi extends FavoritesApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/auth/me/favorites';

  list(): Observable<string[]> {
    return this.http.get<string[]>(this.base);
  }

  add(productId: string): Observable<void> {
    return this.http.put<unknown>(`${this.base}/${encodeURIComponent(productId)}`, null).pipe(map(() => undefined));
  }

  remove(productId: string): Observable<void> {
    return this.http.delete<unknown>(`${this.base}/${encodeURIComponent(productId)}`).pipe(map(() => undefined));
  }
}
