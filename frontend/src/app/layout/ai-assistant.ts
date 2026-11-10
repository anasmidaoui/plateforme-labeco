import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { AssistantAction } from '../../core/api/assistant-api';
import { AiAssistantService } from '../../core/services/ai-assistant-service';

@Component({
  selector: 'app-ai-assistant',
  imports: [FormsModule, RouterLink],
  templateUrl: './ai-assistant.html',
})
export class AiAssistant {
  private readonly router = inject(Router);
  protected readonly assistant = inject(AiAssistantService);
  protected readonly draft = signal('');

  protected send(): void {
    const question = this.draft().trim();
    if (!question) {
      return;
    }
    this.assistant.ask(question);
    this.draft.set('');
  }

  protected askSuggestion(suggestion: string): void {
    this.assistant.ask(suggestion);
  }

  /** Page où revenir après la connexion ; pas les pages de connexion elles-mêmes. */
  protected returnUrl(): string | null {
    const url = this.router.url;
    return /^\/(connexion|inscription)(\?|$)/.test(url) ? null : url;
  }

  /** Ouvre la recherche proposée par l'assistant — sur clic seulement. */
  protected openSearch(action: AssistantAction): void {
    this.assistant.close();
    this.router.navigate(['/recherche'], {
      queryParams: { q: action.q, stock: action.stockOnly ? 1 : null },
    });
  }
}
