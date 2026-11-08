import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map } from 'rxjs';

import { DeliverySite, DeliverySiteInput } from '../models/delivery-site';
import { toUserErrorWith } from './auth-api';

const toUserError = toUserErrorWith(
  "Le service des comptes ne répond pas : vos sites de livraison n'ont pas été modifiés.",
);

/**
 * Sites de livraison du laboratoire connecté (identity-service). Implémentation
 * HTTP par défaut, comme ContactApi : chargée avec les pages qui s'en servent.
 */
@Injectable({ providedIn: 'root', useFactory: () => inject(HttpSitesApi) })
export abstract class SitesApi {
  abstract list(): Observable<DeliverySite[]>;
  abstract create(site: DeliverySiteInput): Observable<DeliverySite>;
  abstract update(id: string, site: DeliverySiteInput): Observable<DeliverySite>;
  /** @returns tous les sites, le nouveau site principal en tête */
  abstract setMain(id: string): Observable<DeliverySite[]>;
  abstract remove(id: string): Observable<void>;
}

@Injectable({ providedIn: 'root' })
export class HttpSitesApi extends SitesApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/auth/me/sites';

  list(): Observable<DeliverySite[]> {
    return this.http.get<DeliverySite[]>(this.base).pipe(
      catchError(toUserErrorWith('Le service des comptes ne répond pas : vos sites ne peuvent pas être affichés.')),
    );
  }

  create(site: DeliverySiteInput): Observable<DeliverySite> {
    return this.http.post<DeliverySite>(this.base, site).pipe(catchError(toUserError));
  }

  update(id: string, site: DeliverySiteInput): Observable<DeliverySite> {
    return this.http
      .put<DeliverySite>(`${this.base}/${encodeURIComponent(id)}`, site)
      .pipe(catchError(toUserError));
  }

  setMain(id: string): Observable<DeliverySite[]> {
    return this.http
      .put<DeliverySite[]>(`${this.base}/${encodeURIComponent(id)}/main`, null)
      .pipe(catchError(toUserError));
  }

  remove(id: string): Observable<void> {
    return this.http.delete<unknown>(`${this.base}/${encodeURIComponent(id)}`).pipe(
      map(() => undefined),
      catchError(toUserError),
    );
  }
}
