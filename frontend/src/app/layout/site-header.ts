import { Component, ElementRef, HostListener, inject, signal } from '@angular/core';
import { Router, RouterLink, RouterLinkActive } from '@angular/router';

import { AuthService } from '../../core/services/auth-service';
import { CartService } from '../../core/services/cart-service';
import { CatalogService } from '../../core/services/catalog-service';
import { FavoritesService } from '../../core/services/favorites-service';
import { SearchBox } from '../../shared/ui/search-box';

@Component({
  selector: 'app-site-header',
  imports: [RouterLink, RouterLinkActive, SearchBox],
  templateUrl: './site-header.html',
})
export class SiteHeader {
  private readonly router = inject(Router);
  private readonly host = inject(ElementRef<HTMLElement>);
  protected readonly catalog = inject(CatalogService);
  protected readonly cart = inject(CartService);
  protected readonly auth = inject(AuthService);
  protected readonly favorites = inject(FavoritesService);
  protected readonly mobileMenuOpen = signal(false);
  protected readonly categoriesOpen = signal(false);

  /** Ferme les menus déroulants dès qu'on clique en dehors de l'en-tête. */
  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    if (!this.host.nativeElement.contains(event.target as Node)) {
      this.categoriesOpen.set(false);
    }
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    this.categoriesOpen.set(false);
    this.mobileMenuOpen.set(false);
  }

  protected toggleMobileMenu(): void {
    this.mobileMenuOpen.update((open) => !open);
  }

  protected closeMobileMenu(): void {
    this.mobileMenuOpen.set(false);
  }

  protected logout(): void {
    this.auth.logout();
    this.router.navigate(['/']);
  }
}
