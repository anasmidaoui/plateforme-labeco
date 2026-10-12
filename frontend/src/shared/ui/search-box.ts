import {
  Component,
  ElementRef,
  HostListener,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { catchError, debounceTime, distinctUntilChanged, map, of, switchMap, tap } from 'rxjs';

import { SearchApi, SearchSuggestion } from '../../core/api/search-api';
import { AiAssistantService } from '../../core/services/ai-assistant-service';

const RECENT_KEY = 'labeco.search.recent.v1';
const RECENT_MAX = 5;
/** Attente après la dernière frappe avant d'interroger le serveur. */
const DEBOUNCE_MS = 200;

let nextId = 0;

/** Option de la liste déroulante, dans l'ordre de navigation au clavier. */
type Option =
  | { kind: 'product'; suggestion: SearchSuggestion }
  | { kind: 'recent'; term: string }
  | { kind: 'all' };

/**
 * Champ de recherche avec suggestions, partagé par l'en-tête et le menu
 * mobile.
 *
 * Les suggestions viennent du serveur : la frappe est ralentie (debounce) et
 * `switchMap` annule la requête précédente, de sorte qu'une réponse lente pour
 * « ga » n'écrase jamais celle de « gants ». Navigable au clavier (↑ ↓ Entrée
 * Échap) selon le motif ARIA « combobox ».
 */
@Component({
  selector: 'app-search-box',
  imports: [FormsModule],
  templateUrl: './search-box.html',
})
export class SearchBox {
  private readonly router = inject(Router);
  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly searchApi = inject(SearchApi);
  protected readonly assistant = inject(AiAssistantService);

  /** Version resserrée du menu mobile : liste en flux, sans images. */
  readonly compact = input(false);
  readonly showAssistant = input(false);
  readonly placeholder = input('Référence, désignation, marque ou CAS…');

  /** Émis après une navigation, pour refermer le menu mobile. */
  readonly navigated = output<void>();

  protected readonly listId = `recherche-${++nextId}`;
  protected readonly query = signal('');
  protected readonly open = signal(false);
  protected readonly active = signal(-1);
  protected readonly loading = signal(false);
  protected readonly recent = signal<string[]>(readRecent());

  private readonly limit = computed(() => (this.compact() ? 4 : 6));

  protected readonly suggestions = toSignal(
    toObservable(this.query).pipe(
      map((q) => q.trim()),
      debounceTime(DEBOUNCE_MS),
      distinctUntilChanged(),
      tap((q) => this.loading.set(q.length >= 2)),
      switchMap((q) =>
        q.length < 2
          ? of([])
          : this.searchApi.suggest(q, this.limit()).pipe(catchError(() => of([]))),
      ),
      tap(() => this.loading.set(false)),
    ),
    { initialValue: [] as SearchSuggestion[] },
  );

  protected readonly options = computed<Option[]>(() => {
    const q = this.query().trim();
    if (!q) {
      return this.recent().map((term) => ({ kind: 'recent' as const, term }));
    }
    const products = this.suggestions().map((suggestion) => ({
      kind: 'product' as const,
      suggestion,
    }));
    return q.length >= 2 ? [...products, { kind: 'all' as const }] : products;
  });

  protected readonly expanded = computed(() => this.open() && this.options().length > 0);

  protected optionId(index: number): string {
    return `${this.listId}-${index}`;
  }

  protected onInput(value: string): void {
    this.query.set(value);
    this.active.set(-1);
    this.open.set(true);
  }

  protected onKeydown(event: KeyboardEvent): void {
    const count = this.options().length;
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault();
        this.open.set(true);
        this.active.set(count ? (this.active() + 1) % count : -1);
        break;
      case 'ArrowUp':
        event.preventDefault();
        this.active.set(count ? (this.active() - 1 + count) % count : -1);
        break;
      case 'Enter': {
        const option = this.options()[this.active()];
        if (this.expanded() && option) {
          event.preventDefault();
          this.choose(option);
        }
        // Sinon, le formulaire est soumis normalement.
        break;
      }
      case 'Escape':
        this.close();
        break;
    }
  }

  protected choose(option: Option): void {
    switch (option.kind) {
      case 'product':
        this.openProduct(option.suggestion.slug);
        break;
      case 'recent':
        this.query.set(option.term);
        this.submit();
        break;
      case 'all':
        this.submit();
        break;
    }
  }

  protected submit(): void {
    const q = this.query().trim();
    if (q) {
      this.remember(q);
    }
    this.close();
    this.router.navigate(['/recherche'], { queryParams: q ? { q } : {} });
    this.navigated.emit();
  }

  protected askAssistant(): void {
    this.close();
    this.assistant.openWith(this.query());
  }

  protected clearRecent(): void {
    this.recent.set([]);
    writeRecent([]);
  }

  private openProduct(slug: string): void {
    this.query.set('');
    this.close();
    this.router.navigate(['/produit', slug]);
    this.navigated.emit();
  }

  private close(): void {
    this.open.set(false);
    this.active.set(-1);
  }

  private remember(term: string): void {
    const next = [term, ...this.recent().filter((item) => item !== term)].slice(0, RECENT_MAX);
    this.recent.set(next);
    writeRecent(next);
  }

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    if (!this.host.nativeElement.contains(event.target as Node)) {
      this.close();
    }
  }
}

// Recherches récentes : simple confort, propre à ce navigateur. Le stockage
// peut être indisponible (navigation privée, stockage bloqué) : on s'en passe.
function readRecent(): string[] {
  try {
    const parsed = JSON.parse(localStorage.getItem(RECENT_KEY) ?? '[]');
    return Array.isArray(parsed) ? parsed.filter((item) => typeof item === 'string').slice(0, RECENT_MAX) : [];
  } catch {
    return [];
  }
}

function writeRecent(terms: string[]): void {
  try {
    localStorage.setItem(RECENT_KEY, JSON.stringify(terms));
  } catch {
    // Stockage indisponible : les récentes ne survivront pas au rechargement.
  }
}
