import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { AuthApi } from '../api/auth-api';
import { MockAuthApi } from '../api/auth-api.mock';
import { AuthService } from '../services/auth-service';
import { authInterceptor } from './auth-interceptor';

describe('authInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let auth: AuthService;
  let router: Router;

  beforeEach(async () => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthApi, useClass: MockAuthApi },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    await firstValueFrom(auth.login({ email: 'client@labeco.ma', password: 'labeco' }));
  });

  afterEach(() => backend.verify());

  it('joint le jeton de la session', () => {
    http.get('/api/orders').subscribe();

    const request = backend.expectOne('/api/orders');
    expect(request.request.headers.get('Authorization')).toBe(`Bearer ${auth.token()}`);
    request.flush([]);
  });

  it('ferme la session et renvoie vers la connexion quand le serveur refuse le jeton', async () => {
    const call = firstValueFrom(http.get('/api/orders'));

    backend.expectOne('/api/orders').flush(
      { detail: 'Votre session doit être renouvelée : reconnectez-vous.' },
      { status: 401, statusText: 'Unauthorized' },
    );

    await expect(call).rejects.toBeTruthy();
    expect(auth.isAuthenticated()).toBe(false);
    expect(router.navigate).toHaveBeenCalledWith(['/connexion'], { queryParams: { suite: '/' } });
  });

  it('ne déconnecte pas pour un refus qui n’est pas un 401', async () => {
    const call = firstValueFrom(http.patch('/api/orders/1/status', { status: 'livree' }));

    backend.expectOne('/api/orders/1/status').flush({ detail: 'Réservé' }, { status: 403, statusText: 'Forbidden' });

    await expect(call).rejects.toBeTruthy();
    expect(auth.isAuthenticated()).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
  });
});
