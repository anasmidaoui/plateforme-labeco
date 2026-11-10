import { Injectable, inject } from '@angular/core';
import { Router } from '@angular/router';

import { AuthService } from './auth-service';

/**
 * Un visiteur consulte le catalogue, rien de plus. Toute autre action
 * (panier, favoris, devis, contact, commande, assistant) demande un compte :
 * sans session, on mène à la connexion, qui ramène ensuite à la page en cours.
 *
 * Les pages entières (panier, devis, commande, compte) sont protégées par
 * authGuard ; ce service garde les boutons posés sur les pages ouvertes.
 */
@Injectable({ providedIn: 'root' })
export class VisitorGate {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  /** Vrai si l'action peut continuer ; sinon, redirige vers la connexion. */
  allow(): boolean {
    if (this.auth.isAuthenticated()) {
      return true;
    }
    this.router.navigate(['/connexion'], { queryParams: { suite: this.router.url } });
    return false;
  }
}
