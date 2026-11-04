import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { AdminBrand, AdminCatalogApi } from '../api/admin-catalog-api';

/**
 * Marques du référentiel : consultation et ajout, sans passer par une fiche
 * produit. Une marque ajoutée ici est proposée dans le champ « Marque » de
 * l'éditeur ; elle n'apparaît dans les filtres de la boutique qu'une fois
 * portée par une référence active.
 */
@Component({
  selector: 'app-admin-brands-page',
  imports: [FormsModule],
  templateUrl: './admin-brands-page.html',
})
export class AdminBrandsPage {
  private readonly admin = inject(AdminCatalogApi);

  /** null tant que la liste n'est pas arrivée. */
  protected readonly brands = signal<AdminBrand[] | null>(null);
  protected readonly query = signal('');
  protected readonly name = signal('');
  protected readonly website = signal('');
  protected readonly busy = signal(false);
  protected readonly message = signal<{ kind: 'ok' | 'error'; text: string } | null>(null);
  /** Marque qui vient d'être ajoutée, mise en évidence dans la liste. */
  protected readonly added = signal<string | null>(null);

  protected readonly filtered = computed(() => {
    const needle = this.query().toLowerCase().trim();
    const all = this.brands() ?? [];
    return needle ? all.filter((brand) => brand.name.toLowerCase().includes(needle)) : all;
  });

  protected readonly unused = computed(
    () => (this.brands() ?? []).filter((brand) => brand.activeProducts === 0).length,
  );

  /** Nom déjà présent, casse ignorée : le serveur le refuserait. */
  protected readonly duplicate = computed(() => {
    const wanted = this.name().trim().toLowerCase();
    return !!wanted && (this.brands() ?? []).some((brand) => brand.name.toLowerCase() === wanted);
  });

  constructor() {
    this.admin.brands().subscribe({
      next: (brands) => this.brands.set(brands),
      error: (error: Error) => this.message.set({ kind: 'error', text: error.message }),
    });
  }

  protected add(): void {
    const name = this.name().trim();
    if (!name || this.duplicate() || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.message.set(null);
    this.admin.createBrand({ name, website: this.website().trim() }).subscribe({
      next: (brand) => {
        this.brands.update((list) =>
          [...(list ?? []), brand].sort((a, b) => a.name.localeCompare(b.name, 'fr')),
        );
        this.added.set(brand.slug);
        this.name.set('');
        this.website.set('');
        this.query.set('');
        this.message.set({
          kind: 'ok',
          text: `Marque « ${brand.name} » ajoutée : elle est proposée dans le champ Marque des fiches produit.`,
        });
        this.busy.set(false);
      },
      error: (error: Error) => {
        this.message.set({ kind: 'error', text: error.message });
        this.busy.set(false);
      },
    });
  }

  /** www.exemple.com plutôt que https://www.exemple.com/ dans le tableau. */
  protected host(url: string): string {
    return url.replace(/^https?:\/\//i, '').replace(/\/$/, '');
  }
}
