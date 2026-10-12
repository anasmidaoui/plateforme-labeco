import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { CatalogService } from '../../core/services/catalog-service';

@Component({
  selector: 'app-site-footer',
  imports: [FormsModule, RouterLink],
  templateUrl: './site-footer.html',
})
export class SiteFooter {
  protected readonly catalog = inject(CatalogService);

  protected readonly email = signal('');
  protected readonly subscribed = signal(false);

  protected readonly year = new Date().getFullYear();

  protected subscribe(): void {
    if (!this.email().includes('@')) {
      return;
    }
    this.subscribed.set(true);
    this.email.set('');
  }
}
