import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { AiAssistant } from './ai-assistant';
import { SiteFooter } from './site-footer';
import { SiteHeader } from './site-header';

/** Coquille de la partie boutique : en-tête fixe, contenu, pied de page, assistant. */
@Component({
  selector: 'app-shop-layout',
  imports: [RouterOutlet, SiteHeader, SiteFooter, AiAssistant],
  template: `
    <app-site-header />
    <main class="w-full pt-[116px] md:pt-[160px] bg-surface min-h-[calc(100vh-280px)]">
      <router-outlet />
    </main>
    <app-site-footer />
    <app-ai-assistant />
  `,
})
export class ShopLayout {}
