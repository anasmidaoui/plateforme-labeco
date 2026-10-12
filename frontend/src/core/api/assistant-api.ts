import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, throwError } from 'rxjs';

/** Recherche que l'assistant propose d'ouvrir dans le catalogue. */
export interface AssistantAction {
  type: 'search';
  q: string;
  stockOnly: boolean;
  /**
   * Nombre de résultats, affiché sur le bouton. Null quand il n'est pas connu
   * du serveur : un compte local diffère de celui de /recherche.
   */
  total: number | null;
}

export interface AssistantTurn {
  author: 'assistant' | 'user';
  text: string;
}

export interface AssistantAnswer {
  text: string;
  productSlugs: string[];
  action: AssistantAction | null;
}

/**
 * Frontière avec l'assistant conversationnel. En cas d'échec — service non
 * configuré, API indisponible — AiAssistantService retombe sur ses réponses
 * locales : l'assistant ne tombe jamais en panne sèche.
 */
export abstract class AssistantApi {
  abstract ask(question: string, history: AssistantTurn[]): Observable<AssistantAnswer>;
}

/** Assistant servi par catalog-service, adossé à Claude. */
@Injectable()
export class HttpAssistantApi extends AssistantApi {
  private readonly http = inject(HttpClient);

  ask(question: string, history: AssistantTurn[]): Observable<AssistantAnswer> {
    return this.http.post<AssistantAnswer>('/api/catalog/assistant', { question, history });
  }
}

/** Aucun assistant distant : les réponses locales sont toujours utilisées. */
@Injectable()
export class OfflineAssistantApi extends AssistantApi {
  ask(): Observable<AssistantAnswer> {
    return throwError(() => new Error('assistant distant non configuré'));
  }
}
