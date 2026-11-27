import { Injectable } from '@angular/core';
import { EMPTY, Observable, of, throwError } from 'rxjs';

import { AuthSession, Credentials, RegistrationPayload, SPACE_ROLE, User } from '../models/user';
import { AuthApi } from './auth-api';

/*
 * Maquette de l'authentification, pour les TESTS seulement.
 *
 * Aucune configuration d'application ne l'importe (app.config.ts et
 * admin/app.config.ts fournissent HttpAuthApi) : rangée à part d'auth-api.ts,
 * elle ne peut plus finir dans le JavaScript livré, ni les identifiants de
 * démonstration ci-dessous avec elle. Ne pas l'importer hors d'un *.spec.ts.
 */

/** Comptes de démonstration : un client B2B et un administrateur. */
export const DEMO_USERS: (User & { password: string })[] = [
  {
    id: 'u001',
    firstName: 'Salma',
    lastName: 'El Amrani',
    email: 'client@labeco.ma',
    password: 'labeco',
    role: 'client',
    company: 'Laboratoire Al Madina Analyses',
    ice: '001842697000054',
    laboratoryType: "Laboratoire d'analyses médicales",
    city: 'Casablanca',
    phone: '+212 6 61 24 88 10',
    creditLimit: 250000,
    creditUsed: 86400,
    accountManager: 'Yassine Benali',
  },
  {
    id: 'u002',
    firstName: 'Yassine',
    lastName: 'Benali',
    email: 'admin@labeco.ma',
    password: 'labeco',
    role: 'admin',
    company: 'LabEco Maroc S.A.R.L.',
    ice: '000112233000078',
    laboratoryType: 'Hub Opérations Casablanca',
    city: 'Casablanca',
    phone: '+212 5 37 00 11 22',
    creditLimit: 0,
    creditUsed: 0,
    accountManager: '—',
  },
];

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

  checkSession(): Observable<User> {
    // Les comptes de démonstration ne changent jamais : rien à rafraîchir.
    return EMPTY;
  }
}
