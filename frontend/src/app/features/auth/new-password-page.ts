import { Component, inject, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';

import { AuthService } from '../../../core/services/auth-service';

/** Les deux saisies doivent concorder : une faute de frappe fermerait l'accès au compte. */
const samePasswords = (group: AbstractControl): ValidationErrors | null =>
  group.get('password')?.value === group.get('confirmation')?.value ? null : { mismatch: true };

/** Page ouverte depuis le lien de l'e-mail « mot de passe oublié ». */
@Component({
  selector: 'app-new-password-page',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './new-password-page.html',
})
export class NewPasswordPage {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);

  /** Jeton du lien reçu par e-mail : /mot-de-passe/nouveau?jeton=… */
  protected readonly token = inject(ActivatedRoute).snapshot.queryParamMap.get('jeton') ?? '';
  protected readonly done = signal(false);
  protected readonly error = signal('');
  protected readonly submitting = signal(false);

  protected readonly form = this.fb.nonNullable.group(
    {
      password: ['', [Validators.required, Validators.minLength(8)]],
      confirmation: ['', Validators.required],
    },
    { validators: samePasswords },
  );

  protected submit(): void {
    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }
    this.error.set('');
    this.submitting.set(true);
    this.auth.confirmPasswordReset(this.token, this.form.controls.password.value).subscribe({
      next: () => {
        this.submitting.set(false);
        this.done.set(true);
      },
      error: (err: Error) => {
        this.submitting.set(false);
        this.error.set(err.message);
      },
    });
  }
}
