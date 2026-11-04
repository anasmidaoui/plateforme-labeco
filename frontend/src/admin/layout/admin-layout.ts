import { ViewportScroller } from '@angular/common';
import { Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { NavigationEnd, PRIMARY_OUTLET, Router, RouterLink, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';

import { SITES } from '../../core/data/sites';
import { AuthService } from '../../core/services/auth-service';
import { BillingService } from '../../core/services/billing-service';
import { CommerceService } from '../../core/services/commerce-service';
import { queryParamSignal } from '../../shared/utils/query-param';

/** Coquille de la console d'administration : barre latérale + barre de supervision. */
@Component({
  selector: 'app-admin-layout',
  imports: [FormsModule, RouterOutlet, RouterLink],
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

  /**
   * Rubrique du menu à mettre en évidence. routerLinkActive ne suffit pas :
   * « Comptes » est /commandes?vue=comptes, « Devis » et « Statistiques »
   * sont des ancres du tableau de bord.
   */
  protected readonly section = computed(() => {
    const tree = this.router.parseUrl(this.url());
    const page = tree.root.children[PRIMARY_OUTLET]?.segments[0]?.path ?? '';
    if (page === 'commandes') {
      return tree.queryParams['vue'] === 'comptes' ? 'comptes' : 'commandes';
    }
    if (page === '') {
      return tree.fragment === 'devis' || tree.fragment === 'statistiques' ? tree.fragment : 'tableau';
    }
    return page;
  });

  constructor() {
    // La barre du haut (h-16) reste collée en haut de l'écran : sans ce
    // décalage, elle masquerait le titre des sections visées par une ancre
    // (#devis).
    inject(ViewportScroller).setOffset([0, 80]);
  }

  protected searchConsole(): void {
    const q = this.consoleQuery().trim();
    this.router.navigate([this.searchTarget()], { queryParams: q ? { q } : {} });
  }

  protected navClass(section: string): string {
    return section === this.section()
      ? 'flex items-center gap-space-sm px-3 py-2.5 rounded-lg font-label-lg text-label-lg bg-primary-container text-on-primary'
      : 'flex items-center gap-space-sm px-3 py-2.5 rounded-lg font-label-lg text-label-lg text-outline-variant hover:bg-surface-container-highest/10 hover:text-surface-container-lowest transition-colors';
  }

  protected toggleSidebar(): void {
    this.sidebarOpen.update((open) => !open);
  }

  protected logout(): void {
    this.auth.logout();
    this.router.navigate(['/connexion']);
  }
}
