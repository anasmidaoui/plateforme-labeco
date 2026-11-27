import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Observable, catchError, throwError } from 'rxjs';

import { AuthSession, Credentials, RegistrationPayload, User } from '../models/user';

/** Frontière avec le backend d'authentification. */
export abstract class AuthApi {
  abstract login(credentials: Credentials): Observable<AuthSession>;
  abstract register(payload: RegistrationPayload): Observable<AuthSession>;
  abstract requestPasswordReset(email: string): Observable<void>;
  /** Nouveau mot de passe, avec le jeton du lien reçu par e-mail. */
  abstract confirmPasswordReset(token: string, password: string): Observable<void>;
  /**
   * Profil à jour du compte de la session (encours, statut du laboratoire…).
   * Supprimé ou désactivé, le compte n'existe plus pour le serveur : 401.
   */
  abstract checkSession(): Observable<User>;
}

/**
 * Comptes servis par identity-service : mots de passe hachés en BCrypt,
 * jeton JWT signé par le serveur. Les refus arrivent en ProblemDetail, dont le
 * `detail` est rédigé pour l'utilisateur : les écrans l'affichent tel quel.
 */
@Injectable()
export class HttpAuthApi extends AuthApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/auth';

  login({ email, password, space }: Credentials): Observable<AuthSession> {
    return this.http
      .post<AuthSession>(`${this.base}/login`, { email, password, space })
      .pipe(catchError(toUserError));
  }

  register(payload: RegistrationPayload): Observable<AuthSession> {
    return this.http
      .post<AuthSession>(`${this.base}/register`, payload)
      .pipe(catchError(toUserError));
  }

  requestPasswordReset(email: string): Observable<void> {
    return this.http
      .post<void>(`${this.base}/password-reset`, { email })
      .pipe(catchError(toUserError));
  }

  confirmPasswordReset(token: string, password: string): Observable<void> {
    return this.http
      .post<void>(`${this.base}/password-reset/confirm`, { token, password })
      .pipe(catchError(toUserError));
  }

  /** L'erreur reste brute : l'intercepteur traite le 401, l'appelant ignore le reste. */
  checkSession(): Observable<User> {
    return this.http.get<User>(`${this.base}/me`);
  }
}

/**
 * Message affichable : celui du serveur pour un refus, `fallback` sinon (panne,
 * réseau). À passer à catchError.
 */
export const toUserErrorWith =
  (fallback: string) =>
  (error: HttpErrorResponse): Observable<never> => {
    const detail = (error.error as { detail?: unknown } | null)?.detail;
    const refused = error.status >= 400 && error.status < 500;
    return throwError(() => new Error(refused && typeof detail === 'string' ? detail : fallback));
  };

export const toUserError = toUserErrorWith(
  'Service de connexion momentanément indisponible. Réessayez dans quelques instants.',
);
