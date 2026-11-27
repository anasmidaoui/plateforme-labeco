import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { AuthApi } from '../../core/api/auth-api';
import { MockAuthApi } from '../../core/api/auth-api.mock';
import { AUTH_SPACE } from '../../core/services/auth-service';
import { AdminLoginPage } from './admin-login-page';
import { DEMO_ACCOUNT, DemoAccount } from './demo-account';

/**
 * Le compte de démonstration de la console. Les tests compilent, comme la
 * production, demo-account.ts tel quel : seule la configuration
 * « development » d'angular.json le remplace (ng serve admin).
 */
describe('Connexion à la console : compte de démonstration', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AUTH_SPACE, useValue: 'console' },
        { provide: AuthApi, useClass: MockAuthApi },
      ],
    });
  });

  const demoButton = (root: HTMLElement) => root.querySelector<HTMLButtonElement>('[data-testid="demo-account"]');

  it('aucun compte de démonstration hors compilation de développement', () => {
    expect(DEMO_ACCOUNT).toBeNull();
  });

  it('ni bouton ni identifiants affichés, et rien de prérempli', () => {
    const fixture = TestBed.createComponent(AdminLoginPage);
    fixture.detectChanges();
    const root: HTMLElement = fixture.nativeElement;

    expect(demoButton(root)).toBeNull();
    expect(root.textContent).not.toContain('démonstration');
    expect(root.textContent).not.toContain('mot de passe :');
    expect((root.querySelector('#email') as HTMLInputElement).value).toBe('');
    expect((root.querySelector('#password') as HTMLInputElement).value).toBe('');
  });

  it('en développement, le bouton préremplit le compte fourni par demo-account.development.ts', () => {
    const fixture = TestBed.createComponent(AdminLoginPage);
    // Ce que ferait le remplacement de fichier de la compilation de développement.
    const account: DemoAccount = { email: 'demo@exemple.test', password: 'mot-de-passe-de-test' };
    (fixture.componentInstance as unknown as { demo: DemoAccount }).demo = account;
    fixture.detectChanges();
    const root: HTMLElement = fixture.nativeElement;

    demoButton(root)!.click();
    fixture.detectChanges();

    expect(root.textContent).toContain('demo@exemple.test');
    expect((root.querySelector('#email') as HTMLInputElement).value).toBe('demo@exemple.test');
    expect((root.querySelector('#password') as HTMLInputElement).value).toBe('mot-de-passe-de-test');
  });
});
