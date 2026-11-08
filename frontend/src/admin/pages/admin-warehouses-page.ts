import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { AdminCatalogApi, AdminWarehouse } from '../api/admin-catalog-api';

/**
 * Dépôts : création, nom et ville, suppression d'un dépôt vide. Un dépôt
 * créé ici apparaît aussitôt dans l'onglet « Prix & stock » de chaque
 * référence, où son stock se saisit.
 */
@Component({
  selector: 'app-admin-warehouses-page',
  imports: [FormsModule],
  templateUrl: './admin-warehouses-page.html',
})
export class AdminWarehousesPage {
  private readonly api = inject(AdminCatalogApi);

  /** null tant que la liste n'est pas arrivée. */
  protected readonly warehouses = signal<AdminWarehouse[] | null>(null);
  /** Dépôt ouvert dans le formulaire ; null pour une création. */
  protected readonly editing = signal<AdminWarehouse | null>(null);
  protected readonly code = signal('');
  protected readonly name = signal('');
  protected readonly city = signal('');
  protected readonly confirmingDelete = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly message = signal<{ kind: 'ok' | 'error'; text: string } | null>(null);

  /** Même règle que inventory-service : 2 à 12 lettres, chiffres ou tirets. */
  protected readonly codeValid = computed(() => /^[A-Z0-9-]{2,12}$/.test(this.code().trim().toUpperCase()));
  protected readonly canSave = computed(
    () => !this.busy() && !!this.name().trim() && !!this.city().trim() && (!!this.editing() || this.codeValid()),
  );
  protected readonly totalUnits = computed(() =>
    (this.warehouses() ?? []).reduce((total, warehouse) => total + warehouse.unitsOnHand, 0),
  );

  constructor() {
    this.api.warehouses().subscribe({
      next: (warehouses) => this.warehouses.set(warehouses),
      error: (error: Error) => this.message.set({ kind: 'error', text: error.message }),
    });
  }

  protected edit(warehouse: AdminWarehouse): void {
    this.editing.set(warehouse);
    this.code.set(warehouse.code);
    this.name.set(warehouse.name);
    this.city.set(warehouse.city);
    this.confirmingDelete.set(null);
    this.message.set(null);
  }

  protected cancel(): void {
    this.resetForm();
    this.message.set(null);
  }

  protected save(): void {
    if (!this.canSave()) {
      return;
    }
    const current = this.editing();
    const input = { code: this.code().trim().toUpperCase(), name: this.name().trim(), city: this.city().trim() };
    this.busy.set(true);
    this.message.set(null);
    const request = current ? this.api.updateWarehouse(current.code, input) : this.api.createWarehouse(input);
    request.subscribe({
      next: (saved) => {
        this.warehouses.update((list) => {
          const all = list ?? [];
          return all.some((warehouse) => warehouse.code === saved.code)
            ? all.map((warehouse) => (warehouse.code === saved.code ? saved : warehouse))
            : [...all, saved];
        });
        this.resetForm();
        this.busy.set(false);
        this.message.set({
          kind: 'ok',
          text: current
            ? `Dépôt « ${saved.name} » enregistré.`
            : `Dépôt « ${saved.name} » créé : saisissez son stock dans l'onglet « Prix & stock » de chaque référence.`,
        });
      },
      error: (error: Error) => {
        this.busy.set(false);
        this.message.set({ kind: 'error', text: error.message });
      },
    });
  }

  protected askDelete(warehouse: AdminWarehouse): void {
    this.message.set(null);
    this.confirmingDelete.update((current) => (current === warehouse.code ? null : warehouse.code));
  }

  protected remove(warehouse: AdminWarehouse): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.api.deleteWarehouse(warehouse.code).subscribe({
      next: () => {
        this.warehouses.update((list) => (list ?? []).filter((candidate) => candidate.code !== warehouse.code));
        if (this.editing()?.code === warehouse.code) {
          this.resetForm();
        }
        this.confirmingDelete.set(null);
        this.busy.set(false);
        this.message.set({ kind: 'ok', text: `Dépôt « ${warehouse.name} » supprimé.` });
      },
      error: (error: Error) => {
        this.busy.set(false);
        this.message.set({ kind: 'error', text: error.message });
      },
    });
  }

  private resetForm(): void {
    this.editing.set(null);
    this.code.set('');
    this.name.set('');
    this.city.set('');
  }
}
