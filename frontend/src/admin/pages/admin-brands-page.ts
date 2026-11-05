import { Component, DestroyRef, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';

import { AdminBrand, AdminCatalogApi } from '../api/admin-catalog-api';

/** Ce que catalog-service accepte (il vérifie aussi le contenu du fichier). */
const LOGO_TYPES = ['image/png', 'image/jpeg', 'image/webp'];
const LOGO_MAX_BYTES = 512 * 1024;

/**
 * Marques du référentiel : consultation, ajout et modification (nom, site,
 * logo), sans passer par une fiche produit. Une marque ajoutée ici est
 * proposée dans le champ « Marque » de l'éditeur ; elle n'apparaît dans les
 * filtres de la boutique qu'une fois portée par une référence active.
 */
@Component({
  selector: 'app-admin-brands-page',
  imports: [FormsModule],
  templateUrl: './admin-brands-page.html',
})
export class AdminBrandsPage {
  private readonly admin = inject(AdminCatalogApi);
  private readonly form = viewChild.required<ElementRef<HTMLFormElement>>('brandForm');

  /** null tant que la liste n'est pas arrivée. */
  protected readonly brands = signal<AdminBrand[] | null>(null);
  protected readonly query = signal('');
  /** Marque ouverte dans le formulaire ; null pour un ajout. */
  protected readonly editing = signal<AdminBrand | null>(null);
  protected readonly name = signal('');
  protected readonly website = signal('');
  /** Nouveau logo choisi, envoyé à l'enregistrement. */
  protected readonly logo = signal<File | null>(null);
  protected readonly logoPreview = signal<string | null>(null);
  /** Logo actuel à retirer à l'enregistrement. */
  protected readonly removeLogo = signal(false);
  protected readonly logoError = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly message = signal<{ kind: 'ok' | 'error'; text: string } | null>(null);
  /** Marque qui vient d'être enregistrée, mise en évidence dans la liste. */
  protected readonly saved = signal<string | null>(null);

  protected readonly filtered = computed(() => {
    const needle = this.query().toLowerCase().trim();
    const all = this.brands() ?? [];
    return needle ? all.filter((brand) => brand.name.toLowerCase().includes(needle)) : all;
  });

  protected readonly unused = computed(
    () => (this.brands() ?? []).filter((brand) => brand.activeProducts === 0).length,
  );

  /** Nom déjà porté par une autre marque, casse ignorée : le serveur le refuserait. */
  protected readonly duplicate = computed(() => {
    const wanted = this.name().trim().toLowerCase();
    const self = this.editing()?.slug;
    return (
      !!wanted &&
      (this.brands() ?? []).some((brand) => brand.slug !== self && brand.name.toLowerCase() === wanted)
    );
  });

  /** Logo affiché dans le formulaire : le nouveau, sinon l'actuel s'il n'est pas retiré. */
  protected readonly shownLogo = computed(
    () => this.logoPreview() ?? (this.removeLogo() ? null : (this.editing()?.logoUrl ?? null)),
  );

  constructor() {
    this.admin.brands().subscribe({
      next: (brands) => this.brands.set(brands),
      error: (error: Error) => this.message.set({ kind: 'error', text: error.message }),
    });
    inject(DestroyRef).onDestroy(() => this.setPreview(null));
  }

  protected edit(brand: AdminBrand): void {
    this.resetForm();
    this.editing.set(brand);
    this.name.set(brand.name);
    this.website.set(brand.website ?? '');
    this.message.set(null);
    const form = this.form().nativeElement;
    form.scrollIntoView({ behavior: 'smooth', block: 'start' });
    form.querySelector<HTMLInputElement>('#brand-name')?.focus({ preventScroll: true });
  }

  protected cancel(): void {
    this.resetForm();
    this.message.set(null);
  }

  protected pickLogo(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    // Vidé pour qu'un même fichier, choisi à nouveau, redéclenche change.
    input.value = '';
    if (!file) {
      return;
    }
    if (!LOGO_TYPES.includes(file.type)) {
      this.logoError.set('Choisissez une image PNG, JPEG ou WebP.');
      return;
    }
    if (file.size > LOGO_MAX_BYTES) {
      this.logoError.set(`Image trop lourde (${Math.ceil(file.size / 1024)} Ko) : 512 Ko au plus.`);
      return;
    }
    this.logoError.set(null);
    this.logo.set(file);
    this.setPreview(URL.createObjectURL(file));
    this.removeLogo.set(false);
  }

  /** Abandonne le logo choisi ; sans nouveau logo, retire l'actuel. */
  protected dropLogo(): void {
    this.logoError.set(null);
    if (this.logo()) {
      this.logo.set(null);
      this.setPreview(null);
    } else {
      this.removeLogo.set(true);
    }
  }

  protected save(): void {
    const name = this.name().trim();
    if (!name || this.duplicate() || this.busy()) {
      return;
    }
    const current = this.editing();
    const fields = { name, website: this.website().trim() };
    this.busy.set(true);
    this.message.set(null);
    const request = current ? this.admin.updateBrand(current.slug, fields) : this.admin.createBrand(fields);
    request.subscribe({
      next: (brand) => {
        this.store(brand);
        const logo = this.logoRequest(brand);
        if (!logo) {
          this.done(brand, !current);
          return;
        }
        logo.subscribe({
          next: (withLogo) => {
            this.store(withLogo);
            this.done(withLogo, !current);
          },
          // La marque est enregistrée : on la garde ouverte pour réessayer le logo seul.
          error: (error: Error) => {
            this.editing.set(brand);
            this.message.set({ kind: 'error', text: `Marque « ${brand.name} » enregistrée, mais pas son logo : ${error.message}` });
            this.busy.set(false);
          },
        });
      },
      error: (error: Error) => {
        this.message.set({ kind: 'error', text: error.message });
        this.busy.set(false);
      },
    });
  }

  private logoRequest(brand: AdminBrand): Observable<AdminBrand> | null {
    const file = this.logo();
    if (file) {
      return this.admin.setBrandLogo(brand.slug, file);
    }
    if (this.removeLogo() && brand.logoUrl) {
      return this.admin.removeBrandLogo(brand.slug);
    }
    return null;
  }

  /** Remplace la marque dans la liste, ou l'y ajoute, en gardant l'ordre alphabétique. */
  private store(brand: AdminBrand): void {
    this.brands.update((list) =>
      [...(list ?? []).filter((candidate) => candidate.slug !== brand.slug), brand].sort((a, b) =>
        a.name.localeCompare(b.name, 'fr'),
      ),
    );
  }

  private done(brand: AdminBrand, created: boolean): void {
    this.resetForm();
    this.saved.set(brand.slug);
    this.query.set('');
    this.message.set({
      kind: 'ok',
      text: created
        ? `Marque « ${brand.name} » ajoutée : elle est proposée dans le champ Marque des fiches produit.`
        : `Marque « ${brand.name} » enregistrée.`,
    });
    this.busy.set(false);
  }

  private resetForm(): void {
    this.editing.set(null);
    this.name.set('');
    this.website.set('');
    this.logo.set(null);
    this.setPreview(null);
    this.removeLogo.set(false);
    this.logoError.set(null);
  }

  /** L'aperçu est une URL blob: locale, libérée dès qu'elle ne sert plus. */
  private setPreview(url: string | null): void {
    const previous = this.logoPreview();
    if (previous) {
      URL.revokeObjectURL(previous);
    }
    this.logoPreview.set(url);
  }

  /** www.exemple.com plutôt que https://www.exemple.com/ dans le tableau. */
  protected host(url: string): string {
    return url.replace(/^https?:\/\//i, '').replace(/\/$/, '');
  }

  protected initials(name: string): string {
    return name.slice(0, 2).toUpperCase();
  }
}
