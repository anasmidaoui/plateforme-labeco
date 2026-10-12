import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { AuthService } from '../services/auth-service';

/**
 * Protège la console. Elle n'ouvre de session qu'aux administrateurs (voir
 * AUTH_SPACE) : sans session, retour à sa page de connexion, cible gardée.
 */
export const adminGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  const router = inject(Router);

  if (auth.isAdmin()) {
    return true;
  }
  return router.createUrlTree(['/connexion'], { queryParams: { suite: state.url } });
};
