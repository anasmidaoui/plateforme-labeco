import { Component, computed, effect, inject, signal } from '@angular/core';
import { FormArray, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { toSignal } from '@angular/core/rxjs-interop';

import { Quote } from '../../../core/models/commerce';
import { AuthService } from '../../../core/services/auth-service';
import { CartService } from '../../../core/services/cart-service';
import { CatalogService } from '../../../core/services/catalog-service';
import { CommerceService } from '../../../core/services/commerce-service';
import { DirhamPipe } from '../../../shared/pipes/dirham-pipe';

@Component({
  selector: 'app-quote-page',
  imports: [ReactiveFormsModule, RouterLink, DirhamPipe],
  templateUrl: './quote-page.html',
})
export class QuotePage {
  private readonly fb = inject(FormBuilder);
  private readonly route = inject(ActivatedRoute);
  private readonly commerce = inject(CommerceService);
  private readonly cart = inject(CartService);
  private readonly auth = inject(AuthService);
  protected readonly catalog = inject(CatalogService);

  private readonly params = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  protected readonly submitted = signal<Quote | null>(null);

  protected readonly structures = [
    { value: "Laboratoire d'analyses privé", hint: 'Biologie médicale, pathologie, biochimie' },
    { value: 'Université / Faculté / R&D', hint: 'Laboratoires de recherche fondamentale' },
    { value: 'CHU / Hôpital public', hint: "Marchés publics & bons de commande d'État" },
    { value: 'Industrie pharmaceutique / agro', hint: 'Contrôle qualité physico-chimique & GMP' },
  ];

  /** Un envoi à la fois : un double clic ferait deux demandes. */
  protected readonly sending = signal(false);
  protected readonly sendError = signal<string | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    laboratoryType: [this.structures[0].value, Validators.required],
    company: ['', [Validators.required, Validators.minLength(2)]],
    ice: ['', [Validators.required, Validators.pattern(/^\d{15}$/)]],
    deliveryCity: ['', Validators.required],
    contactName: ['', Validators.required],
    email: ['', [Validators.required, Validators.email]],
    phone: ['', [Validators.required, Validators.pattern(/^[+0-9 ]{9,20}$/)]],
    deadline: [''],
    budget: [''],
    comment: [''],
    needsTechnicalVisit: [false],
    lines: this.fb.array<ReturnType<QuotePage['createLine']>>([]),
  });

  protected get lines(): FormArray {
    return this.form.controls.lines as unknown as FormArray;
  }

  /** Total indicatif des lignes reconnues au catalogue. */
  protected readonly estimate = computed(() => {
    void this.linesVersion();
    return this.lines.controls.reduce((total, control) => {
      const ref = control.get('ref')?.value as string;
      const quantity = Number(control.get('quantity')?.value ?? 0);
      const product = ref ? this.catalog.productByRef(ref.trim().toUpperCase()) : undefined;
      return total + (product ? product.price * quantity : 0);
    }, 0);
  });

  /** Sert à recalculer l'estimation à chaque modification du FormArray. */
  private readonly linesVersion = signal(0);

  constructor() {
    this.form.controls.lines.valueChanges.subscribe(() =>
      this.linesVersion.update((version) => version + 1),
    );

    // Pré-remplissage : identité du compte connecté.
    effect(() => {
      const user = this.auth.user();
      if (user && !this.form.controls.company.value) {
        this.form.patchValue({
          company: user.company,
          ice: user.ice,
          deliveryCity: user.city,
          contactName: `${user.firstName} ${user.lastName}`,
          email: user.email,
          phone: user.phone,
          laboratoryType: user.laboratoryType,
        });
      }
    });

    this.prefillLines();
  }

  protected createLine(ref = '', label = '', quantity = 1) {
    return this.fb.nonNullable.group({
      ref: [ref],
      label: [label, Validators.required],
      quantity: [quantity, [Validators.required, Validators.min(1)]],
    });
  }

  protected addLine(): void {
    this.lines.push(this.createLine());
    this.linesVersion.update((version) => version + 1);
  }

  protected removeLine(index: number): void {
    this.lines.removeAt(index);
    this.linesVersion.update((version) => version + 1);
  }

  /** Complète le libellé dès qu'une référence connue est saisie. */
  protected resolveRef(index: number): void {
    const control = this.lines.at(index);
    const ref = String(control.get('ref')?.value ?? '').trim().toUpperCase();
    const product = this.catalog.productByRef(ref);
    if (product) {
      control.patchValue({ ref, label: product.name });
    }
  }

  protected submit(): void {
    if (this.form.invalid || this.sending()) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    this.sending.set(true);
    this.sendError.set(null);
    this.commerce
      .submitQuoteRequest({
        company: value.company,
        ice: value.ice,
        contactName: value.contactName,
        email: value.email,
        phone: value.phone,
        laboratoryType: value.laboratoryType,
        deliveryCity: value.deliveryCity,
        deadline: value.deadline,
        budget: value.budget,
        comment: value.comment,
        needsTechnicalVisit: value.needsTechnicalVisit,
        lines: this.lines.controls.map((control) => ({
          ref: String(control.get('ref')?.value ?? ''),
          label: String(control.get('label')?.value ?? ''),
          quantity: Number(control.get('quantity')?.value ?? 1),
        })),
      })
      .subscribe({
        next: (quote) => {
          this.sending.set(false);
          this.submitted.set(quote);
          window.scrollTo({ top: 0, behavior: 'smooth' });
        },
        // Le formulaire reste rempli : rien n'est perdu, l'envoi peut être relancé.
        error: (error: Error) => {
          this.sending.set(false);
          this.sendError.set(error.message);
        },
      });
  }

  /** Lignes initiales : référence passée en URL, sinon contenu du panier. */
  private prefillLines(): void {
    const ref = this.params().get('ref');
    const fromCart = this.params().get('depuis') === 'panier';

    if (ref) {
      const product = this.catalog.productByRef(ref);
      const quantity = Number(this.params().get('qte') ?? 1);
      this.lines.push(this.createLine(ref, product?.name ?? '', quantity || 1));
    } else if (fromCart && this.cart.lines().length) {
      for (const line of this.cart.lines()) {
        this.lines.push(this.createLine(line.product.ref, line.product.name, line.quantity));
      }
    }

    if (!this.lines.length) {
      this.addLine();
    }
  }
}
