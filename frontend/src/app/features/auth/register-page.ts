import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { AuthService } from '../../../core/services/auth-service';

@Component({
  selector: 'app-register-page',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './register-page.html',
})
export class RegisterPage {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly step = signal(1);
  protected readonly error = signal('');

  protected readonly laboratoryTypes = [
    "Laboratoire d'analyses médicales",
    'Université / Faculté / R&D',
    'CHU / Hôpital public',
    'Industrie pharmaceutique',
    'Industrie agroalimentaire',
    'Laboratoire vétérinaire',
    'Organisme de contrôle / métrologie',
  ];

  protected readonly form = this.fb.nonNullable.group({
    company: ['', [Validators.required, Validators.minLength(2)]],
    ice: ['', [Validators.required, Validators.pattern(/^\d{15}$/)]],
    laboratoryType: [this.laboratoryTypes[0], Validators.required],
    address: ['', Validators.required],
    city: ['', Validators.required],
    postalCode: ['', [Validators.required, Validators.pattern(/^\d{5}$/)]],
    firstName: ['', Validators.required],
    lastName: ['', Validators.required],
    role: ['', Validators.required],
    email: ['', [Validators.required, Validators.email]],
    phone: ['', [Validators.required, Validators.pattern(/^[+0-9 ]{9,20}$/)]],
    password: ['', [Validators.required, Validators.minLength(8)]],
    acceptsTerms: [false, Validators.requiredTrue],
    wantsNewsletter: [true],
  });

  /** Champs à valider avant de passer à l'étape « interlocuteur ». */
  private readonly stepOneFields = [
    'company',
    'ice',
    'laboratoryType',
    'address',
    'city',
    'postalCode',
  ] as const;

  protected nextStep(): void {
    const invalid = this.stepOneFields.some((field) => this.form.controls[field].invalid);
    if (invalid) {
      for (const field of this.stepOneFields) {
        this.form.controls[field].markAsTouched();
      }
      return;
    }
    this.step.set(2);
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.error.set('');
    this.auth.register(this.form.getRawValue()).subscribe({
      next: () => this.router.navigate(['/compte']),
      error: (err: Error) => this.error.set(err.message),
    });
  }
}
