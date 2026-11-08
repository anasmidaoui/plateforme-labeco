import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Observable, catchError, map, of, throwError } from 'rxjs';

import { DEMO_USERS } from '../data/operations';
import { AuthSession, Credentials, RegistrationPayload, SPACE_ROLE, User } from '../models/user';

/** Frontière avec le backend d'authentification. */
export abstract class AuthApi {
  abstract login(credentials: Credentials): Observable<AuthSession>;
  abstract register(payload: RegistrationPayload): Observable<AuthSession>;
  abstract requestPasswordReset(email: string): Observable<void>;
  /** Nouveau mot de passe, avec le jeton du lien reçu par e-mail. */
  abstract confirmPasswordReset(token: string, password: string): Observable<void>;
  /**
   * Demande au serveur si le compte de la session existe encore et reste
   * actif : supprimé ou désactivé, il répond 401.
   */
  abstract checkSession(): Observable<void>;
}

/** Durée de vie de la session simulée : 8 heures, comme un JWT court. */
const SESSION_TTL_MS = 8 * 60 * 60 * 1000;

const fakeToken = (user: User): string => {
  const header = btoa(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
  const body = btoa(
    JSON.stringify({ sub: user.id, email: user.email, role: user.role, iat: Date.now() }),
  );
  return `${header}.${body}.mock-signature`;
};

const toSession = (user: User): AuthSession => ({
  user,
  token: fakeToken(user),
  expiresAt: Date.now() + SESSION_TTL_MS,
});

@Injectable()
export class MockAuthApi extends AuthApi {
  login({ email, password, space = 'boutique' }: Credentials): Observable<AuthSession> {
    const match = DEMO_USERS.find(
      (user) => user.email.toLowerCase() === email.trim().toLowerCase() && user.password === password,
    );
    if (!match) {
      return throwError(() => new Error('Identifiants incorrects. Vérifiez votre e-mail professionnel et votre mot de passe.'));
    }
    // Même règle qu'identity-service : chaque site n'ouvre que son rôle.
    if (match.role !== SPACE_ROLE[space]) {
      return throwError(
        () =>
          new Error(
            space === 'boutique'
              ? "Ce compte d'administration se connecte sur la console LabEco, pas sur la boutique."
              : 'La console est réservée au personnel LabEco. Connectez-vous sur la boutique.',
          ),
      );
    }
    const { password: _ignored, ...user } = match;
    return of(toSession(user));
  }

  register(payload: RegistrationPayload): Observable<AuthSession> {
    const user: User = {
      id: `u${Date.now()}`,
      firstName: payload.firstName,
      lastName: payload.lastName,
      email: payload.email,
      role: 'client',
      company: payload.company,
      ice: payload.ice,
      laboratoryType: payload.laboratoryType,
      city: payload.city,
      phone: payload.phone,
      creditLimit: 50000,
      creditUsed: 0,
      accountManager: 'Yassine Benali',
    };
    return of(toSession(user));
  }

  requestPasswordReset(email: string): Observable<void> {
    // Le backend réel enverra le lien ; la maquette confirme simplement l'envoi.
    void email;
    return of(void 0);
  }

  confirmPasswordReset(token: string, password: string): Observable<void> {
    void token;
    void password;
    return of(void 0);
  }

  checkSession(): Observable<void> {
    // Les comptes de démonstration ne sont jamais supprimés.
    return of(void 0);
  }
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
  checkSession(): Observable<void> {
    return this.http.get<unknown>(`${this.base}/me`).pipe(map(() => undefined));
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
