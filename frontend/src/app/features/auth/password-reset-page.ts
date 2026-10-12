import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { AuthService } from '../../../core/services/auth-service';

@Component({
  selector: 'app-password-reset-page',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './password-reset-page.html',
})
export class PasswordResetPage {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);

  protected readonly sent = signal(false);
  protected readonly error = signal('');

  protected readonly form = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
  });

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.error.set('');
    this.auth.requestPasswordReset(this.form.controls.email.value).subscribe({
      next: () => this.sent.set(true),
      error: (err: Error) => this.error.set(err.message),
    });
  }
}
