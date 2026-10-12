import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';

import { SITES } from '../../core/data/sites';
import { AuthService } from '../../core/services/auth-service';

/**
 * Connexion à la console. identity-service n'y ouvre de session qu'aux
 * administrateurs, pour 2 heures (JWT_ADMIN_TTL) au lieu de 8 sur la boutique.
 */
@Component({
  selector: 'app-admin-login-page',
  imports: [ReactiveFormsModule],
  templateUrl: './admin-login-page.html',
})
export class AdminLoginPage {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly shopUrl = SITES.boutique;
  protected readonly error = signal('');
  protected readonly loading = signal(false);

  protected readonly form = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', Validators.required],
  });

  constructor() {
    // Déjà connecté : directement à la console.
    if (this.auth.isAdmin()) {
      this.router.navigateByUrl(this.target());
    }
  }

  private target(): string {
    const suite = this.route.snapshot.queryParamMap.get('suite');
    // Une adresse interne seulement : « suite » vient de l'URL, il ne doit pas mener ailleurs.
    return suite && suite.startsWith('/') && !suite.startsWith('//') ? suite : '/';
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.loading()) {
      return;
    }
    this.loading.set(true);
    this.error.set('');
    this.auth.login(this.form.getRawValue()).subscribe({
      next: () => {
        this.loading.set(false);
        this.router.navigateByUrl(this.target());
      },
      error: (err: Error) => {
        this.loading.set(false);
        this.error.set(err.message);
      },
    });
  }

  /** Compte administrateur de démonstration. */
  protected useDemo(): void {
    this.form.patchValue({ email: 'admin@labeco.ma', password: 'labeco' });
  }
}
