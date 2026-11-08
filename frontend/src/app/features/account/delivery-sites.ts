import { NgTemplateOutlet } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';

import { SitesApi } from '../../../core/api/sites-api';
import { DeliverySite, DeliverySiteInput } from '../../../core/models/delivery-site';

/**
 * Sites de livraison du laboratoire : vraies adresses (identity-service),
 * ajout, modification, suppression et choix du site principal. Le site
 * principal est proposé d'abord à la commande.
 */
@Component({
  selector: 'app-delivery-sites',
  imports: [ReactiveFormsModule, NgTemplateOutlet],
  templateUrl: './delivery-sites.html',
})
export class DeliverySites {
  private readonly api = inject(SitesApi);
  private readonly fb = inject(FormBuilder);

  /** null tant que la liste n'est pas arrivée. */
  protected readonly sites = signal<DeliverySite[] | null>(null);
  /** Formulaire ouvert : un site à modifier, 'nouveau' pour un ajout, null fermé. */
  protected readonly editing = signal<DeliverySite | 'nouveau' | null>(null);
  protected readonly confirmingDelete = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly message = signal<{ kind: 'ok' | 'error'; text: string } | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    label: ['', [Validators.required, Validators.maxLength(80)]],
    contactName: ['', Validators.maxLength(120)],
    phone: ['', Validators.pattern(/^[+0-9 ]{9,20}$/)],
    address: ['', [Validators.required, Validators.maxLength(200)]],
    city: ['', [Validators.required, Validators.maxLength(80)]],
    postalCode: ['', [Validators.required, Validators.pattern(/^\d{5}$/)]],
  });

  constructor() {
    this.api.list().subscribe({
      next: (sites) => this.sites.set(sites),
      error: (error: Error) => this.message.set({ kind: 'error', text: error.message }),
    });
  }

  protected openNew(): void {
    this.form.reset();
    this.message.set(null);
    this.confirmingDelete.set(null);
    this.editing.set('nouveau');
  }

  protected openEdit(site: DeliverySite): void {
    this.form.reset({
      label: site.label,
      contactName: site.contactName ?? '',
      phone: site.phone ?? '',
      address: site.address,
      city: site.city,
      postalCode: site.postalCode ?? '',
    });
    this.message.set(null);
    this.confirmingDelete.set(null);
    this.editing.set(site);
  }

  protected isEditing(site: DeliverySite): boolean {
    const current = this.editing();
    return current !== null && current !== 'nouveau' && current.id === site.id;
  }

  protected cancel(): void {
    this.editing.set(null);
  }

  protected save(): void {
    if (this.form.invalid || this.busy()) {
      this.form.markAllAsTouched();
      return;
    }
    const current = this.editing();
    const input: DeliverySiteInput = this.form.getRawValue();
    this.busy.set(true);
    this.message.set(null);
    const request =
      current && current !== 'nouveau' ? this.api.update(current.id, input) : this.api.create(input);
    request.subscribe({
      next: (saved) => {
        this.sites.update((list) => {
          const others = (list ?? []).filter((site) => site.id !== saved.id);
          return saved.main ? [saved, ...others] : [...others, saved].sort((a, b) => Number(b.main) - Number(a.main));
        });
        this.editing.set(null);
        this.busy.set(false);
        this.message.set({ kind: 'ok', text: `Site « ${saved.label} » enregistré.` });
      },
      error: (error: Error) => {
        this.busy.set(false);
        this.message.set({ kind: 'error', text: error.message });
      },
    });
  }

  protected setMain(site: DeliverySite): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.message.set(null);
    this.api.setMain(site.id).subscribe({
      next: (sites) => {
        this.sites.set(sites);
        this.busy.set(false);
        this.message.set({ kind: 'ok', text: `« ${site.label} » est maintenant votre site principal.` });
      },
      error: (error: Error) => {
        this.busy.set(false);
        this.message.set({ kind: 'error', text: error.message });
      },
    });
  }

  protected askDelete(site: DeliverySite): void {
    this.editing.set(null);
    this.message.set(null);
    this.confirmingDelete.update((current) => (current === site.id ? null : site.id));
  }

  protected remove(site: DeliverySite): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.api.remove(site.id).subscribe({
      next: () => {
        this.sites.update((list) => (list ?? []).filter((candidate) => candidate.id !== site.id));
        this.confirmingDelete.set(null);
        this.busy.set(false);
        this.message.set({ kind: 'ok', text: `Site « ${site.label} » supprimé.` });
      },
      error: (error: Error) => {
        this.busy.set(false);
        this.message.set({ kind: 'error', text: error.message });
      },
    });
  }

  protected invalid(name: keyof DeliverySiteInput): boolean {
    const control = this.form.controls[name];
    return control.touched && control.invalid;
  }
}
