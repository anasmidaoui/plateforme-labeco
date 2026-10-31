import { ViewportScroller } from '@angular/common';
import { Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';

import { SITES } from '../../core/data/sites';
import { AuthService } from '../../core/services/auth-service';
import { BillingService } from '../../core/services/billing-service';
import { CommerceService } from '../../core/services/commerce-service';
import { queryParamSignal } from '../../shared/utils/query-param';

/** Coquille de la console d'administration : barre latérale + barre de supervision. */
@Component({
  selector: 'app-admin-layout',
  imports: [FormsModule, RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './admin-layout.html',
})
export class AdminLayout {
  private readonly router = inject(Router);
  protected readonly auth = inject(AuthService);
  protected readonly commerce = inject(CommerceService);
  protected readonly billing = inject(BillingService);

  protected readonly sidebarOpen = signal(false);

  /** « Retour à la boutique » : un autre site, à sa propre adresse. */
  protected readonly shopUrl = SITES.boutique;

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      map(() => this.router.url),
    ),
    { initialValue: this.router.url },
  );

  /** Reprend le filtre de la page affichée, et le suit quand il change. */
  private readonly urlQuery = queryParamSignal('q').value;
  protected readonly consoleQuery = linkedSignal(() => this.urlQuery());

  /**
   * Liste visée par la barre : une référence de commande, ou une recherche
   * lancée hors du catalogue, mène aux commandes ; sinon on reste au catalogue.
   */
  protected readonly searchTarget = computed(() =>
    /^\s*CMD-/i.test(this.consoleQuery()) || !this.url().startsWith('/catalogue')
      ? '/commandes'
      : '/catalogue',
  );

  constructor() {
    // La barre du haut (h-16) reste collée en haut de l'écran : sans ce
    // décalage, elle masquerait le titre des sections visées par une ancre
    // (#categories, #devis).
    inject(ViewportScroller).setOffset([0, 80]);
  }

  protected searchConsole(): void {
    const q = this.consoleQuery().trim();
    this.router.navigate([this.searchTarget()], { queryParams: q ? { q } : {} });
  }

  protected toggleSidebar(): void {
    this.sidebarOpen.update((open) => !open);
  }

  protected logout(): void {
    this.auth.logout();
    this.router.navigate(['/connexion']);
  }
}
