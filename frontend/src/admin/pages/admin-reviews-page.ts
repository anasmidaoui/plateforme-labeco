import { Component, computed, inject, signal } from '@angular/core';

import { ModeratedReview, ReviewApi, ReviewStatus } from '../../core/api/review-api';
import { SITES } from '../../core/data/sites';
import { RatingStars } from '../../shared/ui/rating-stars';

type ReviewFilter = ReviewStatus | 'tous';

/**
 * Modération des avis laboratoires. Un avis n'apparaît sur la boutique, et ne
 * compte dans la note du produit, qu'une fois publié ici.
 */
@Component({
  selector: 'app-admin-reviews-page',
  imports: [RatingStars],
  templateUrl: './admin-reviews-page.html',
})
export class AdminReviewsPage {
  private readonly api = inject(ReviewApi);
  protected readonly shopUrl = SITES.boutique;

  protected readonly tabs: { id: ReviewFilter; label: string }[] = [
    { id: 'pending', label: 'À modérer' },
    { id: 'published', label: 'Publiés' },
    { id: 'rejected', label: 'Refusés' },
    { id: 'tous', label: 'Tous' },
  ];

  protected readonly statusLabels: Record<ReviewStatus, string> = {
    pending: 'En attente',
    published: 'Publié',
    rejected: 'Refusé',
  };

  protected readonly reviews = signal<ModeratedReview[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly filter = signal<ReviewFilter>('pending');
  /** Avis dont la décision est en cours d'envoi : ses boutons sont bloqués. */
  protected readonly busy = signal<number | null>(null);

  protected readonly counts = computed(() => {
    const all = this.reviews();
    const count = (status: ReviewStatus) => all.filter((review) => review.status === status).length;
    return {
      pending: count('pending'),
      published: count('published'),
      rejected: count('rejected'),
      tous: all.length,
    } as Record<ReviewFilter, number>;
  });

  protected readonly filtered = computed(() =>
    this.filter() === 'tous'
      ? this.reviews()
      : this.reviews().filter((review) => review.status === this.filter()),
  );

  constructor() {
    this.reload();
  }

  protected reload(): void {
    this.loading.set(true);
    this.api.forModeration().subscribe({
      next: (reviews) => {
        this.reviews.set(reviews);
        this.loading.set(false);
        this.error.set(null);
      },
      error: () => {
        this.loading.set(false);
        this.error.set('catalog-service ne répond pas : les avis ne peuvent pas être affichés.');
      },
    });
  }

  protected moderate(review: ModeratedReview, status: 'published' | 'rejected'): void {
    this.busy.set(review.id);
    this.api.moderate(review.id, status).subscribe({
      next: (updated) => {
        this.busy.set(null);
        this.error.set(null);
        this.reviews.update((reviews) =>
          reviews.map((candidate) => (candidate.id === updated.id ? updated : candidate)),
        );
      },
      error: (error: Error) => {
        this.busy.set(null);
        this.error.set(error.message);
      },
    });
  }

  /** « 2026-11-10T02:45:55Z » → « 10/11/2026 ». */
  protected day(instant: string | null): string {
    return instant ? instant.slice(0, 10).split('-').reverse().join('/') : '';
  }
}
