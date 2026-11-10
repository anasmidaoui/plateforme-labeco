import { computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';

import {
  ModeratedReview,
  MyReview,
  ProductReview,
  ReviewApi,
  ReviewInput,
} from '../../../core/api/review-api';
import { AuthService } from '../../../core/services/auth-service';
import { ProductReviews } from './product-reviews';

class StubReviewApi extends ReviewApi {
  publishedReviews: ProductReview[] = [];
  myReview: MyReview = { eligible: false, review: null };
  mineCalls = 0;
  submitted: ReviewInput[] = [];

  published(): Observable<ProductReview[]> {
    return of(this.publishedReviews);
  }

  mine(): Observable<MyReview> {
    this.mineCalls++;
    return of(this.myReview);
  }

  submit(_slug: string, input: ReviewInput): Observable<MyReview> {
    this.submitted.push(input);
    return of({
      eligible: true,
      review: { ...input, status: 'pending', updatedAt: '2026-11-10T10:00:00Z' },
    });
  }

  forModeration(): Observable<ModeratedReview[]> {
    return of([]);
  }

  moderate(): Observable<ModeratedReview> {
    throw new Error('non utilisé');
  }
}

class FakeAuth {
  readonly user = signal<{ id: string } | null>(null);
  readonly isAuthenticated = computed(() => this.user() !== null);
}

describe('ProductReviews', () => {
  let api: StubReviewApi;
  let auth: FakeAuth;

  beforeEach(() => {
    api = new StubReviewApi();
    auth = new FakeAuth();
    TestBed.configureTestingModule({
      imports: [ProductReviews],
      providers: [
        provideRouter([]),
        { provide: ReviewApi, useValue: api },
        { provide: AuthService, useValue: auth },
      ],
    });
  });

  async function render(reviewCount = 0): Promise<ComponentFixture<ProductReviews>> {
    const fixture = TestBed.createComponent(ProductReviews);
    fixture.componentRef.setInput('slug', 'acetonitrile');
    fixture.componentRef.setInput('rating', reviewCount ? 4.5 : 0);
    fixture.componentRef.setInput('reviewCount', reviewCount);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  const text = (fixture: ComponentFixture<ProductReviews>) =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('sans avis publié : ni fausse note, ni faux avis', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Aucun avis pour le moment.');
    expect(text(fixture)).not.toContain('Moyenne');
    expect(text(fixture)).toContain('Connectez-vous');
    expect(api.mineCalls).toBe(0);
  });

  it('affiche les avis publiés avec leur signature et leur date', async () => {
    api.publishedReviews = [
      {
        id: 1,
        rating: 5,
        title: 'Très pur',
        body: 'Aucun pic parasite en gradient.',
        author: "Laboratoire d'analyses médicales — Casablanca",
        date: '2026-11-10',
      },
    ];
    const fixture = await render(1);

    expect(text(fixture)).toContain("Laboratoire d'analyses médicales — Casablanca");
    expect(text(fixture)).toContain('10/11/2026');
    expect(text(fixture)).toContain('Moyenne de 1 avis publié');
  });

  it('un client qui n’a pas reçu le produit est informé, sans formulaire', async () => {
    auth.user.set({ id: 'u1' });
    const fixture = await render();

    expect(text(fixture)).toContain('une fois une commande contenant cette référence livrée');
    expect(fixture.nativeElement.querySelector('form')).toBeNull();
  });

  it('un client qui a reçu le produit envoie son avis, mis en attente de validation', async () => {
    auth.user.set({ id: 'u1' });
    api.myReview = { eligible: true, review: null };
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    (root.querySelector('[aria-label="4 étoiles"]') as HTMLButtonElement).click();
    const body = root.querySelector('textarea') as HTMLTextAreaElement;
    body.value = 'Conforme au certificat, bien conditionné.';
    body.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    root.querySelector('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();

    expect(api.submitted).toEqual([
      { rating: 4, title: '', body: 'Conforme au certificat, bien conditionné.' },
    ]);
    expect(text(fixture)).toContain('Merci ! Votre avis sera publié après vérification');
    expect(text(fixture)).toContain('En attente de validation');
  });

  it('refuse l’envoi sans note ou avec un texte trop court', async () => {
    auth.user.set({ id: 'u1' });
    api.myReview = { eligible: true, review: null };
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    const body = root.querySelector('textarea') as HTMLTextAreaElement;
    body.value = 'Très bien, conforme.';
    body.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    root.querySelector('form')!.dispatchEvent(new Event('submit'));

    expect(api.submitted).toEqual([]);
    expect((root.querySelector('button[type="submit"]') as HTMLButtonElement).disabled).toBe(true);
  });
});
