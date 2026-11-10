import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError } from 'rxjs';

import { toUserErrorWith } from './auth-api';

const toUserError = toUserErrorWith(
  'Le service des avis ne répond pas. Réessayez dans quelques instants.',
);

/** pending : en attente de validation ; seuls les avis « published » sont affichés. */
export type ReviewStatus = 'pending' | 'published' | 'rejected';

/** Avis publié, tel qu'affiché sur la fiche produit. */
export interface ProductReview {
  id: number;
  rating: number;
  title: string | null;
  body: string;
  /** « Type de laboratoire — ville », jamais le nom du client. */
  author: string;
  /** AAAA-MM-JJ */
  date: string;
}

/** Avis du client connecté sur un produit, quel que soit son état. */
export interface OwnReview {
  rating: number;
  title: string | null;
  body: string;
  status: ReviewStatus;
  updatedAt: string;
}

export interface MyReview {
  /** Le laboratoire du client a reçu ce produit (commande livrée). */
  eligible: boolean;
  review: OwnReview | null;
}

export interface ReviewInput {
  rating: number;
  title: string;
  body: string;
}

/** Avis vu par la console, avec son produit. */
export interface ModeratedReview {
  id: number;
  status: ReviewStatus;
  rating: number;
  title: string | null;
  body: string;
  author: string;
  productSlug: string;
  productName: string;
  createdAt: string;
  updatedAt: string;
  moderatedAt: string | null;
}

/**
 * Avis des laboratoires, servis par catalog-service. Implémentation HTTP par
 * défaut, comme ContactApi : chargée avec les pages qui s'en servent.
 */
@Injectable({ providedIn: 'root', useFactory: () => inject(HttpReviewApi) })
export abstract class ReviewApi {
  abstract published(slug: string): Observable<ProductReview[]>;
  abstract mine(slug: string): Observable<MyReview>;
  /** Crée ou modifie l'avis du client ; il repasse en attente de validation. */
  abstract submit(slug: string, input: ReviewInput): Observable<MyReview>;
  abstract forModeration(): Observable<ModeratedReview[]>;
  abstract moderate(id: number, status: 'published' | 'rejected'): Observable<ModeratedReview>;
}

@Injectable({ providedIn: 'root' })
export class HttpReviewApi extends ReviewApi {
  private readonly http = inject(HttpClient);

  published(slug: string): Observable<ProductReview[]> {
    return this.http
      .get<ProductReview[]>(`/api/catalog/products/${encodeURIComponent(slug)}/reviews`)
      .pipe(catchError(toUserError));
  }

  mine(slug: string): Observable<MyReview> {
    return this.http
      .get<MyReview>(`/api/catalog/my-reviews/${encodeURIComponent(slug)}`)
      .pipe(catchError(toUserError));
  }

  submit(slug: string, input: ReviewInput): Observable<MyReview> {
    return this.http
      .put<MyReview>(`/api/catalog/my-reviews/${encodeURIComponent(slug)}`, input)
      .pipe(catchError(toUserError));
  }

  forModeration(): Observable<ModeratedReview[]> {
    return this.http.get<ModeratedReview[]>('/api/catalog/admin/reviews').pipe(catchError(toUserError));
  }

  moderate(id: number, status: 'published' | 'rejected'): Observable<ModeratedReview> {
    return this.http
      .put<ModeratedReview>(`/api/catalog/admin/reviews/${id}/status`, { status })
      .pipe(catchError(toUserError));
  }
}
