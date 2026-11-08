import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';

import { AuthApi, HttpAuthApi } from '../api/auth-api';
import { authInterceptor } from '../interceptors/auth-interceptor';
import { AuthService, SESSION_CHECK_MS } from './auth-service';

describe('AuthService.watchSession', () => {
  let auth: AuthService;
  let backend: HttpTestingController;
  let router: Router;

  beforeEach(() => {
    localStorage.clear();
    vi.useFakeTimers();
    // jsdom se dit « prerender » ; un vrai onglet affiché est « visible ».
    vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('visible');
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthApi, useClass: HttpAuthApi },
      ],
    });
    auth = TestBed.inject(AuthService);
    backend = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);

    auth.login({ email: 'client@labeco.ma', password: 'labeco' }).subscribe();
    backend.expectOne('/api/auth/login').flush({
      user: { id: 'u1', firstName: 'Salma', lastName: 'El Amrani', email: 'client@labeco.ma', role: 'client' },
      token: 'jwt-salma',
      expiresAt: Date.now() + 8 * 3600_000,
    });
  });

  afterEach(() => {
    backend.verify();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('ferme la session dès que le serveur ne reconnaît plus le compte (supprimé ou désactivé)', () => {
    auth.watchSession();
    vi.advanceTimersByTime(0);

    const check = backend.expectOne('/api/auth/me');
    expect(check.request.headers.get('Authorization')).toBe('Bearer jwt-salma');
    check.flush(
      { code: 'SESSION_EXPIRED', detail: 'Votre session a expiré.' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(auth.isAuthenticated()).toBe(false);
    expect(router.navigate).toHaveBeenCalledWith(['/connexion'], { queryParams: { suite: '/' } });
  });

  it('revérifie chaque minute, et une panne ne déconnecte personne', () => {
    auth.watchSession();
    vi.advanceTimersByTime(0);
    backend.expectOne('/api/auth/me').flush({ id: 'u1' });

    vi.advanceTimersByTime(SESSION_CHECK_MS);
    backend.expectOne('/api/auth/me').flush('<html>Bad Gateway</html>', { status: 502, statusText: 'Bad Gateway' });

    expect(auth.isAuthenticated()).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('rafraîchit le profil : un laboratoire validé entre-temps affiche son encours', () => {
    auth.watchSession();
    vi.advanceTimersByTime(0);
    backend.expectOne('/api/auth/me').flush({
      id: 'u1', firstName: 'Salma', lastName: 'El Amrani', email: 'client@labeco.ma', role: 'client',
      creditLimit: 50000, paymentTermsDays: 30, organizationStatus: 'active',
    });

    expect(auth.user()?.creditLimit).toBe(50000);
    expect(auth.user()?.organizationStatus).toBe('active');
    expect(auth.token()).toBe('jwt-salma');
  });

  it('ne sollicite pas le serveur sans session', () => {
    auth.logout();
    auth.watchSession();
    vi.advanceTimersByTime(SESSION_CHECK_MS * 2);

    backend.expectNone('/api/auth/me');
  });
});
