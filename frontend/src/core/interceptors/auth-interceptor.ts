import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';

import { AuthService } from '../services/auth-service';

/**
 * Ajoute le jeton de session aux appels sortants.
 *
 * Un 401 sur un appel qui portait un jeton veut dire que le serveur ne le
 * reconnaît plus (expiré, ou émis avant une mise à jour) : la session locale ne
 * vaut plus rien. On la ferme et on renvoie vers la connexion, qui ramènera
 * ensuite à la page en cours.
 */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  const token = auth.token();
  if (!token) {
    return next(request);
  }
  return next(request.clone({ setHeaders: { Authorization: `Bearer ${token}` } })).pipe(
    catchError((error: unknown) => {
      // auth.token() === token : plusieurs appels refusés en même temps ne
      // déconnectent qu'une fois, et jamais une session ouverte entre-temps.
      if (error instanceof HttpErrorResponse && error.status === 401 && auth.token() === token) {
        auth.logout();
        router.navigate(['/connexion'], { queryParams: { suite: router.url } });
      }
      return throwError(() => error);
    }),
  );
};
