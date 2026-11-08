import { Component, computed, effect, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { SitesApi } from '../../../core/api/sites-api';
import { Order, PAYMENT_LABELS, PaymentMethod } from '../../../core/models/commerce';
import { DeliverySite } from '../../../core/models/delivery-site';
import { AuthService } from '../../../core/services/auth-service';
import { CartService } from '../../../core/services/cart-service';
import { CommerceService } from '../../../core/services/commerce-service';
import { DirhamPipe } from '../../../shared/pipes/dirham-pipe';

@Component({
  selector: 'app-checkout-page',
  imports: [ReactiveFormsModule, RouterLink, DirhamPipe],
  templateUrl: './checkout-page.html',
})
export class CheckoutPage {
  private readonly fb = inject(FormBuilder);
  private readonly commerce = inject(CommerceService);
  protected readonly cart = inject(CartService);
  protected readonly auth = inject(AuthService);
  private readonly sitesApi = inject(SitesApi);

  /** Sites enregistrés du laboratoire, proposés au-dessus du formulaire d'adresse. */
  protected readonly sites = signal<DeliverySite[]>([]);
  protected readonly selectedSite = signal<string | null>(null);

  protected readonly step = signal(1);
  protected readonly placedOrder = signal<Order | null>(null);
  protected readonly error = signal('');
  /** Bloque un second envoi pendant le premier : un double clic ferait deux commandes. */
  protected readonly submitting = signal(false);
  protected readonly paymentLabels = PAYMENT_LABELS;

  protected readonly paymentMethods: { value: PaymentMethod; icon: string; hint: string }[] = [
    { value: 'bon-de-commande', icon: 'receipt_long', hint: 'Marchés publics, mandat administratif' },
    { value: 'compte-30j', icon: 'account_balance_wallet', hint: 'Encours validé sur votre compte B2B' },
    { value: 'virement', icon: 'account_balance', hint: 'RIB transmis avec la facture proforma' },
    { value: 'carte', icon: 'credit_card', hint: 'Paiement sécurisé CMI 3D Secure' },
  ];

  protected readonly form = this.fb.nonNullable.group({
    deliveryContact: ['', Validators.required],
    deliveryAddress: ['', Validators.required],
    deliveryCity: ['', Validators.required],
    deliveryPostalCode: ['', [Validators.required, Validators.pattern(/^\d{5}$/)]],
    deliveryPhone: ['', [Validators.required, Validators.pattern(/^[+0-9 ]{9,20}$/)]],
    billingSameAsDelivery: [true],
    billingAddress: [''],
    purchaseOrderNumber: [''],
    paymentMethod: ['bon-de-commande' as PaymentMethod, Validators.required],
    deliveryNotes: [''],
    acceptsTerms: [false, Validators.requiredTrue],
  });

  /** Étape 1 : coordonnées de livraison ; étape 2 : paiement ; étape 3 : revue. */
  protected readonly deliveryValid = computed(() => {
    void this.formVersion();
    const controls = this.form.controls;
    return (
      controls.deliveryContact.valid &&
      controls.deliveryAddress.valid &&
      controls.deliveryCity.valid &&
      controls.deliveryPostalCode.valid &&
      controls.deliveryPhone.valid
    );
  });

  private readonly formVersion = signal(0);

  constructor() {
    this.form.valueChanges.subscribe(() => this.formVersion.update((v) => v + 1));

    effect(() => {
      const user = this.auth.user();
      if (user && !this.form.controls.deliveryContact.value) {
        this.form.patchValue({
          deliveryContact: `${user.company} — ${user.firstName} ${user.lastName}`,
          deliveryCity: user.city,
          deliveryPhone: user.phone,
        });
      }
    });

    // Le site principal pré-remplit l'adresse ; les autres sont à un clic.
    if (this.auth.isAuthenticated()) {
      this.sitesApi.list().subscribe({
        next: (sites) => {
          this.sites.set(sites);
          const main = sites.find((site) => site.main);
          if (main && !this.form.controls.deliveryAddress.value) {
            this.useSite(main);
          }
        },
        // Sans la liste, la saisie libre reste possible.
        error: () => this.sites.set([]),
      });
    }
  }

  /** Recopie un site enregistré dans le formulaire, qui reste modifiable. */
  protected useSite(site: DeliverySite): void {
    const user = this.auth.user();
    this.selectedSite.set(site.id);
    this.form.patchValue({
      deliveryAddress: site.address,
      deliveryCity: site.city,
      deliveryPostalCode: site.postalCode ?? '',
      ...(site.contactName && user ? { deliveryContact: `${user.company} — ${site.contactName}` } : {}),
      ...(site.phone ? { deliveryPhone: site.phone } : {}),
    });
  }

  protected goToStep(step: number): void {
    if (step === 2 && !this.deliveryValid()) {
      this.form.markAllAsTouched();
      return;
    }
    this.step.set(step);
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  protected submit(): void {
    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }
    this.error.set('');
    this.submitting.set(true);
    const lines = this.cart.lines().map((line) => ({
      ref: line.product.ref,
      name: line.product.shortName,
      quantity: line.quantity,
      unitPrice: line.unitPrice,
    }));
    this.commerce.placeOrder(this.form.getRawValue(), lines, this.cart.totals().subtotalHt).subscribe({
      next: (order) => {
        // Commande enregistrée : le panier est vidé, ici et sur cart-service.
        this.cart.clear();
        this.submitting.set(false);
        this.placedOrder.set(order);
        window.scrollTo({ top: 0, behavior: 'smooth' });
      },
      error: (error: unknown) => {
        this.submitting.set(false);
        this.error.set(orderErrorMessage(error));
      },
    });
  }
}

/**
 * Message d'un refus de commande. order-service rédige le sien pour
 * l'utilisateur (prix modifié, référence retirée…) : on l'affiche tel quel.
 */
const orderErrorMessage = (error: unknown): string => {
  const detail = error instanceof HttpErrorResponse ? (error.error as { detail?: unknown } | null)?.detail : null;
  if (typeof detail === 'string' && detail) {
    return detail;
  }
  return "La commande n'a pas pu être enregistrée. Votre panier est conservé : réessayez dans un instant.";
};
