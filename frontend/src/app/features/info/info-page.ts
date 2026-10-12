import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { map } from 'rxjs';

import { BRANDS } from '../../../core/data/brands';
import { COMPANY, isToFill } from '../../../core/data/company';
import { INFO_PAGES } from '../../../core/data/info-pages';

/**
 * Pages d'information du pied de page (à propos, mentions légales, CGV…).
 * Une seule mise en page ; le contenu vient de core/data/info-pages.ts, choisi
 * par la donnée `page` de la route.
 */
@Component({
  selector: 'app-info-page',
  imports: [RouterLink],
  templateUrl: './info-page.html',
})
export class InfoPage {
  private readonly route = inject(ActivatedRoute);

  protected readonly company = COMPANY;
  protected readonly brands = BRANDS;
  protected readonly isToFill = isToFill;

  private readonly slug = toSignal(this.route.data.pipe(map((data) => data['page'] as string)), {
    initialValue: this.route.snapshot.data['page'] as string,
  });

  protected readonly page = computed(() => INFO_PAGES[this.slug()]);

  /** Ancre d'une section, pour le sommaire des pages juridiques. */
  protected anchor(heading: string): string {
    return heading
      .normalize('NFD')
      .replace(/\p{M}/gu, '')
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/(^-|-$)/g, '');
  }

  /** Un texte qui contient encore une valeur à renseigner est signalé à l'écran. */
  protected incomplete(text: string): boolean {
    return text.includes('[à compléter]');
  }
}
