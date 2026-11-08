import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { firstValueFrom } from 'rxjs';

import { HttpAuthApi } from './auth-api';

describe('HttpAuthApi', () => {
  let api: HttpAuthApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [HttpAuthApi, provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(HttpAuthApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('envoie e-mail et mot de passe, sans l’option « rester connecté »', async () => {
    const session = firstValueFrom(api.login({ email: 'client@labeco.ma', password: 'labeco', rememberMe: true }));

    const request = http.expectOne('/api/auth/login');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ email: 'client@labeco.ma', password: 'labeco' });
    request.flush({ user: { id: 'u1' }, token: 'jwt', expiresAt: 1 });

    expect((await session).token).toBe('jwt');
  });

  it('affiche le message du serveur pour un refus', async () => {
    const login = firstValueFrom(api.login({ email: 'x@labo.ma', password: 'faux' }));

    http.expectOne('/api/auth/login').flush(
      { detail: 'Identifiants incorrects. Vérifiez votre e-mail professionnel et votre mot de passe.' },
      { status: 401, statusText: 'Unauthorized' },
    );

    await expect(login).rejects.toThrow('Identifiants incorrects');
  });

  it('envoie le jeton du lien avec le nouveau mot de passe', async () => {
    const done = firstValueFrom(api.confirmPasswordReset('jeton-du-mail', 'nouveau-mdp-2026'));

    const request = http.expectOne('/api/auth/password-reset/confirm');
    expect(request.request.body).toEqual({ token: 'jeton-du-mail', password: 'nouveau-mdp-2026' });
    request.flush(null, { status: 204, statusText: 'No Content' });

    await expect(done).resolves.toBeNull();
  });

  it('vérifie le compte de la session auprès de /api/auth/me', async () => {
    const check = firstValueFrom(api.checkSession(), { defaultValue: 'fini' });

    const request = http.expectOne('/api/auth/me');
    expect(request.request.method).toBe('GET');
    request.flush({ id: 'u1', email: 'client@labeco.ma' });

    await expect(check).resolves.toBeUndefined();
  });

  it('remplace une panne par un message générique, jamais par une trace technique', async () => {
    const register = firstValueFrom(api.requestPasswordReset('x@labo.ma'));

    http.expectOne('/api/auth/password-reset').flush('<html>Bad Gateway</html>', {
      status: 502,
      statusText: 'Bad Gateway',
    });

    await expect(register).rejects.toThrow('momentanément indisponible');
  });
});
