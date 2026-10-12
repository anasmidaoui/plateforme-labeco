import { Component, computed, effect, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';

import { CONTACT_SUBJECTS, ContactApi, ContactSubject } from '../../../core/api/contact-api';
import { COMPANY, isToFill } from '../../../core/data/company';
import { AuthService } from '../../../core/services/auth-service';

/**
 * Page « Assistance & Contact ». Le message est enregistré par
 * identity-service puis transmis par e-mail au service client.
 */
@Component({
  selector: 'app-contact-page',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './contact-page.html',
})
export class ContactPage {
  private readonly fb = inject(FormBuilder);
  private readonly api = inject(ContactApi);
  private readonly route = inject(ActivatedRoute);
  protected readonly auth = inject(AuthService);

  protected readonly subjects = CONTACT_SUBJECTS;
  protected readonly company = COMPANY;
  protected readonly isToFill = isToFill;
  protected readonly maxLength = 5000;

  private readonly params = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  protected readonly form = this.fb.nonNullable.group({
    subject: ['commercial' as ContactSubject, Validators.required],
    name: ['', [Validators.required, Validators.maxLength(120)]],
    company: ['', Validators.maxLength(160)],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(160)]],
    phone: ['', Validators.pattern(/^[+0-9 ().-]{6,30}$/)],
    orderReference: ['', Validators.maxLength(40)],
    message: ['', [Validators.required, Validators.minLength(10), Validators.maxLength(5000)]],
    website: [''],
  });

  protected readonly sending = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly sentReference = signal<string | null>(null);

  private readonly formVersion = signal(0);
  protected readonly subject = computed(() => {
    void this.formVersion();
    return this.form.controls.subject.value;
  });
  protected readonly messageLength = computed(() => {
    void this.formVersion();
    return this.form.controls.message.value.length;
  });

  constructor() {
    this.form.valueChanges.subscribe(() => this.formVersion.update((version) => version + 1));

    // ?sujet=sav (lien « Étalonnage & SAV » du pied de page), ?commande=CMD-…
    effect(() => {
      const subject = this.params().get('sujet');
      if (this.subjects.some((candidate) => candidate.value === subject)) {
        this.form.controls.subject.setValue(subject as ContactSubject);
      }
      const order = this.params().get('commande');
      if (order) {
        this.form.patchValue({ subject: 'commande', orderReference: order });
      }
    });

    // Connecté : identité pré-remplie, comme sur le formulaire de devis.
    effect(() => {
      const user = this.auth.user();
      if (user && !this.form.controls.name.value) {
        this.form.patchValue({
          name: `${user.firstName} ${user.lastName}`,
          company: user.company,
          email: user.email,
          phone: user.phone,
        });
      }
    });
  }

  protected invalid(control: keyof typeof this.form.controls): boolean {
    const field = this.form.controls[control];
    return field.invalid && (field.touched || field.dirty);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.sending()) {
      return;
    }
    this.sending.set(true);
    this.error.set(null);
    this.api.send(this.form.getRawValue()).subscribe({
      next: ({ reference }) => {
        this.sending.set(false);
        this.sentReference.set(reference);
        window.scrollTo({ top: 0, behavior: 'smooth' });
      },
      error: (error: Error) => {
        this.sending.set(false);
        this.error.set(error.message);
      },
    });
  }

  protected newMessage(): void {
    this.sentReference.set(null);
    this.form.patchValue({ message: '', orderReference: '' });
    this.form.markAsUntouched();
  }
}
