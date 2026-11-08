import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { Router } from '@angular/router';

import { FavoritesApi } from '../api/favorites-api';
import { Product } from '../models/catalog';
import { AuthService } from './auth-service';

/**
 * Favoris du client connecté, conservés par identity-service : chargés à
 * l'ouverture de session, vidés à sa fermeture. Ajouter ou retirer met
 * l'écran à jour tout de suite, puis revient en arrière si le serveur refuse.
 */
@Injectable({ providedIn: 'root' })
export class FavoritesService {
  /** Absente des tests qui ne la déclarent pas : le service reste alors vide. */
  private readonly api = inject(FavoritesApi, { optional: true });
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  private readonly idsSignal = signal<string[]>([]);
  /** Identifiants de produit, derniers ajouts d'abord. */
  readonly ids = this.idsSignal.asReadonly();
  readonly count = computed(() => this.idsSignal().length);
  private readonly idSet = computed(() => new Set(this.idsSignal()));

  /** Change à la connexion et à la déconnexion, pas au rafraîchissement du profil. */
  private readonly userId = computed(() => this.auth.user()?.id ?? null);

  constructor() {
    effect(() => {
      const userId = this.userId();
      untracked(() => (userId ? this.load() : this.idsSignal.set([])));
    });
  }

  has(productId: string): boolean {
    return this.idSet().has(productId);
  }

  /**
   * Ajoute ou retire. Sans session, mène à la connexion, qui ramène ensuite
   * à la page en cours.
   */
  toggle(product: Product): void {
    if (!this.auth.isAuthenticated()) {
      this.router.navigate(['/connexion'], { queryParams: { suite: this.router.url } });
      return;
    }
    if (!this.api) {
      return;
    }
    const id = product.id;
    const before = this.idsSignal();
    const adding = !this.has(id);
    this.idsSignal.set(adding ? [id, ...before] : before.filter((candidate) => candidate !== id));
    (adding ? this.api.add(id) : this.api.remove(id)).subscribe({
      error: () => this.idsSignal.set(before),
    });
  }

  private load(): void {
    this.api?.list().subscribe({
      next: (ids) => this.idsSignal.set(ids),
      // Service injoignable : les favoris réapparaîtront au prochain chargement.
      error: () => this.idsSignal.set([]),
    });
  }
}
