import { DecimalPipe } from '@angular/common';
import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';

import { MyReview, ProductReview, ReviewApi, ReviewStatus } from '../../../core/api/review-api';
import { AuthService } from '../../../core/services/auth-service';
import { RatingStars } from '../../../shared/ui/rating-stars';

const STATUS_LABELS: Record<ReviewStatus, string> = {
  pending: 'En attente de validation',
  published: 'Publié',
  rejected: 'Non publié',
};

/**
 * Onglet « Avis laboratoires » de la fiche produit.
 *
 * Les avis affichés sont ceux que l'administration a publiés. Un client dont
 * le laboratoire a reçu le produit (commande livrée) peut écrire le sien ou le
 * modifier ; il repasse alors en attente de validation.
 */
@Component({
  selector: 'app-product-reviews',
  imports: [DecimalPipe, FormsModule, RouterLink, RatingStars],
  templateUrl: './product-reviews.html',
})
export class ProductReviews {
  private readonly api = inject(ReviewApi);
  private readonly router = inject(Router);
  protected readonly auth = inject(AuthService);

  readonly slug = input.required<string>();
  readonly rating = input(0);
  readonly reviewCount = input(0);

  protected readonly statusLabels = STATUS_LABELS;
  protected readonly stars = [1, 2, 3, 4, 5];

  protected readonly reviews = signal<ProductReview[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);

  protected readonly mine = signal<MyReview | null>(null);
  protected readonly mineError = signal<string | null>(null);

  protected readonly editing = signal(false);
  protected readonly draftRating = signal(0);
  protected readonly draftTitle = signal('');
  protected readonly draftBody = signal('');
  protected readonly submitting = signal(false);
  protected readonly submitError = signal<string | null>(null);
  protected readonly thanks = signal(false);

  /** Le formulaire s'affiche pour un premier avis, ou sur « Modifier mon avis ». */
  protected readonly showForm = computed(() => {
    const mine = this.mine();
    return !!mine?.eligible && (!mine.review || this.editing());
  });

  protected readonly canSubmit = computed(
    () =>
      this.draftRating() >= 1 &&
      this.draftBody().trim().length >= 10 &&
      this.draftBody().length <= 2000 &&
      !this.submitting(),
  );

  private requests = new Subscription();

  constructor() {
    // Nouvelle fiche, connexion ou déconnexion : tout est relu.
    effect((onCleanup) => {
      const slug = this.slug();
      const signedIn = this.auth.isAuthenticated();
      untracked(() => this.load(slug, signedIn));
      onCleanup(() => this.requests.unsubscribe());
    });
  }

  /** Étoile pleine jusqu'à la note choisie. */
  protected fill(star: number): string {
    return star <= this.draftRating() ? "'FILL' 1" : "'FILL' 0";
  }

  /** Page à rouvrir après la connexion. */
  protected loginReturn(): string {
    return this.router.url;
  }

  protected startEditing(): void {
    const review = this.mine()?.review;
    this.draftRating.set(review?.rating ?? 0);
    this.draftTitle.set(review?.title ?? '');
    this.draftBody.set(review?.body ?? '');
    this.submitError.set(null);
    this.thanks.set(false);
    this.editing.set(true);
  }

  protected cancelEditing(): void {
    this.editing.set(false);
    this.submitError.set(null);
  }

  protected submit(): void {
    if (!this.canSubmit()) {
      return;
    }
    this.submitting.set(true);
    this.submitError.set(null);
    this.api
      .submit(this.slug(), {
        rating: this.draftRating(),
        title: this.draftTitle().trim(),
        body: this.draftBody().trim(),
      })
      .subscribe({
        next: (mine) => {
          this.mine.set(mine);
          this.editing.set(false);
          this.submitting.set(false);
          this.thanks.set(true);
          // Un avis publié qu'on modifie quitte la liste jusqu'à sa nouvelle validation.
          this.reloadPublished(this.slug());
        },
        error: (error: Error) => {
          this.submitting.set(false);
          this.submitError.set(error.message);
        },
      });
  }

  private load(slug: string, signedIn: boolean): void {
    this.requests = new Subscription();
    this.mine.set(null);
    this.mineError.set(null);
    this.editing.set(false);
    this.thanks.set(false);
    this.draftRating.set(0);
    this.draftTitle.set('');
    this.draftBody.set('');
    this.reloadPublished(slug);
    if (signedIn) {
      this.requests.add(
        this.api.mine(slug).subscribe({
          next: (mine) => this.mine.set(mine),
          error: (error: Error) => this.mineError.set(error.message),
        }),
      );
    }
  }

  private reloadPublished(slug: string): void {
    this.loading.set(true);
    this.requests.add(
      this.api.published(slug).subscribe({
        next: (reviews) => {
          this.reviews.set(reviews);
          this.loading.set(false);
          this.loadError.set(null);
        },
        error: (error: Error) => {
          this.reviews.set([]);
          this.loading.set(false);
          this.loadError.set(error.message);
        },
      }),
    );
  }
}
