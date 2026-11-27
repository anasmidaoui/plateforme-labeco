import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';

import { AuthApi } from '../../../core/api/auth-api';
import { MockAuthApi } from '../../../core/api/auth-api.mock';
import { NewPasswordPage } from './new-password-page';

describe('NewPasswordPage', () => {
  let api: MockAuthApi;

  beforeEach(() => {
    localStorage.clear();
    api = new MockAuthApi();
    vi.spyOn(api, 'confirmPasswordReset').mockReturnValue(of(void 0));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'mot-de-passe/nouveau', component: NewPasswordPage }]),
        { provide: AuthApi, useValue: api },
      ],
    });
  });

  async function open(url: string) {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url, NewPasswordPage);
    return harness;
  }

  function type(harness: RouterTestingHarness, id: string, value: string) {
    const input: HTMLInputElement = harness.routeNativeElement!.querySelector(`#${id}`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  function submit(harness: RouterTestingHarness) {
    harness.routeNativeElement!.querySelector('form')!.dispatchEvent(new Event('submit'));
    harness.detectChanges();
  }

  it('n’envoie rien si les deux saisies diffèrent', async () => {
    const harness = await open('/mot-de-passe/nouveau?jeton=abc');
    type(harness, 'newPassword', 'motdepasse-2026');  // gitleaks:allow
    type(harness, 'confirmPassword', 'motdepasse-2025');  // gitleaks:allow

    submit(harness);

    expect(api.confirmPasswordReset).not.toHaveBeenCalled();
    expect(harness.routeNativeElement!.textContent).toContain('ne correspondent pas');
  });

  it('envoie le jeton du lien et confirme le changement', async () => {
    const harness = await open('/mot-de-passe/nouveau?jeton=abc');
    type(harness, 'newPassword', 'motdepasse-2026');  // gitleaks:allow
    type(harness, 'confirmPassword', 'motdepasse-2026');  // gitleaks:allow

    submit(harness);

    expect(api.confirmPasswordReset).toHaveBeenCalledWith('abc', 'motdepasse-2026');
    expect(harness.routeNativeElement!.textContent).toContain('Mot de passe modifié');
  });

  it('signale un lien sans jeton au lieu d’afficher le formulaire', async () => {
    const harness = await open('/mot-de-passe/nouveau');

    expect(harness.routeNativeElement!.textContent).toContain('Lien incomplet');
    expect(harness.routeNativeElement!.querySelector('form')).toBeNull();
  });
});
