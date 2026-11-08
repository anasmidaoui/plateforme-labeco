import { DestroyRef, Injectable, InjectionToken, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { EMPTY, Observable, catchError, exhaustMap, filter, fromEvent, merge, tap, timer } from 'rxjs';

import { AuthApi } from '../api/auth-api';
import { AuthSession, AuthSpace, Credentials, RegistrationPayload, SPACE_ROLE, User } from '../models/user';

/**
 * Site qui héberge l'application : la boutique par défaut, la console le
 * déclare dans son app.config.
 */
export const AUTH_SPACE = new InjectionToken<AuthSpace>('AUTH_SPACE', {
  providedIn: 'root',
  factory: () => 'boutique',
});

/**
 * Une clé par site. Les deux sites ont déjà des origines distinctes, donc des
 * stockages séparés ; des clés différentes évitent toute confusion de plus.
 * v2 (boutique) : jetons émis par identity-service — les sessions v1 portaient
 * un faux jeton de la maquette, changer de clé les a écartées.
 */
const STORAGE_KEYS: Record<AuthSpace, string> = {
  boutique: 'labeco.session.v2',
  console: 'labeco.console.session.v1',
};

/** Délai entre deux vérifications du compte, tant que l'onglet est affiché. */
export const SESSION_CHECK_MS = 60_000;

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly api = inject(AuthApi);
  private readonly destroyRef = inject(DestroyRef);
  readonly space = inject(AUTH_SPACE);
  private readonly storageKey = STORAGE_KEYS[this.space];
  private readonly sessionSignal = signal<AuthSession | null>(
    restoreSession(this.storageKey, this.space),
  );

  readonly session = this.sessionSignal.asReadonly();
  readonly user = computed(() => this.sessionSignal()?.user ?? null);
  readonly isAuthenticated = computed(() => this.sessionSignal() !== null);
  readonly isAdmin = computed(() => this.sessionSignal()?.user.role === 'admin');

  /** Initiales affichées dans la pastille du compte, ex. « SE ». */
  readonly initials = computed(() => {
    const user = this.user();
    return user ? `${user.firstName.charAt(0)}${user.lastName.charAt(0)}`.toUpperCase() : '';
  });

  /** Le site est joint à la demande : le serveur refuse un compte qui n'y a pas sa place. */
  login(credentials: Credentials): Observable<AuthSession> {
    return this.api
      .login({ ...credentials, space: this.space })
      .pipe(tap((session) => this.open(session)));
  }

  register(payload: RegistrationPayload): Observable<AuthSession> {
    return this.api.register(payload).pipe(tap((session) => this.open(session)));
  }

  requestPasswordReset(email: string): Observable<void> {
    return this.api.requestPasswordReset(email);
  }

  confirmPasswordReset(token: string, password: string): Observable<void> {
    return this.api.confirmPasswordReset(token, password);
  }

  logout(): void {
    this.sessionSignal.set(null);
    try {
      localStorage.removeItem(this.storageKey);
    } catch {
      // Stockage indisponible : la session disparaît simplement au rechargement.
    }
  }

  /** Jeton transmis par l'intercepteur HTTP une fois le backend branché. */
  token(): string | null {
    return this.sessionSignal()?.token ?? null;
  }

  /**
   * Le jeton reste valable 8 h même si le compte est supprimé ou désactivé
   * depuis la console : on revérifie donc le compte auprès d'identity-service
   * au démarrage, chaque minute tant que l'onglet est affiché, et dès qu'on y
   * revient. Un refus (401) est traité par l'intercepteur, qui ferme la
   * session et renvoie vers la connexion ; une panne ne déconnecte personne.
   * La réponse rafraîchit le profil : un laboratoire validé entre-temps
   * affiche aussitôt son encours.
   * À appeler une fois, au démarrage de l'application.
   */
  watchSession(): void {
    if (typeof document === 'undefined') {
      return;
    }
    merge(timer(0, SESSION_CHECK_MS), fromEvent(document, 'visibilitychange'))
      .pipe(
        filter(() => document.visibilityState === 'visible' && this.token() !== null),
        // Une vérification à la fois : les autres déclenchements attendent la suivante.
        exhaustMap(() =>
          this.api.checkSession().pipe(
            tap((user) => this.refreshUser(user)),
            catchError(() => EMPTY),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }

  /** Profil relu sur le serveur ; ignoré si la session a changé de compte entre-temps. */
  private refreshUser(user: User): void {
    const session = this.sessionSignal();
    if (session && session.user.id === user.id && user.role === SPACE_ROLE[this.space]) {
      this.open({ ...session, user });
    }
  }

  private open(session: AuthSession): void {
    this.sessionSignal.set(session);
    try {
      localStorage.setItem(this.storageKey, JSON.stringify(session));
    } catch {
      // Idem : session en mémoire uniquement.
    }
  }
}

/** Session expirée, ou d'un rôle que ce site n'accepte pas : ignorée. */
const restoreSession = (key: string, space: AuthSpace): AuthSession | null => {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) {
      return null;
    }
    const session = JSON.parse(raw) as AuthSession;
    return session.expiresAt > Date.now() && session.user?.role === SPACE_ROLE[space] ? session : null;
  } catch {
    return null;
  }
};
