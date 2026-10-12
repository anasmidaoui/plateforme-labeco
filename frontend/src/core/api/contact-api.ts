import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError } from 'rxjs';

import { toUserErrorWith } from './auth-api';

const toUserError = toUserErrorWith(
  'Notre service de messagerie ne répond pas. Appelez-nous, ou réessayez dans quelques instants.',
);

/** Objets proposés par le formulaire ; mêmes codes que identity-service. */
export type ContactSubject = 'commercial' | 'commande' | 'sav' | 'catalogue' | 'compte' | 'autre';

export const CONTACT_SUBJECTS: { value: ContactSubject; label: string; hint: string }[] = [
  {
    value: 'commercial',
    label: 'Question commerciale ou cotation',
    hint: 'Prix, disponibilité, grandes séries',
  },
  {
    value: 'commande',
    label: 'Suivi de commande ou de livraison',
    hint: 'Indiquez la référence CMD-…',
  },
  {
    value: 'sav',
    label: 'SAV, étalonnage et qualification',
    hint: 'IQ/OQ, maintenance, pièces détachées',
  },
  { value: 'catalogue', label: 'Demande de catalogue', hint: 'Catalogue PDF, fiches techniques' },
  { value: 'compte', label: 'Compte client et facturation', hint: 'Accès, encours, factures' },
  { value: 'autre', label: 'Autre demande', hint: 'Partenariat, recrutement, presse…' },
];

export interface ContactRequest {
  subject: ContactSubject;
  name: string;
  email: string;
  phone: string;
  company: string;
  orderReference: string;
  message: string;
  /** Champ piège, invisible : laissé vide par un humain. */
  website: string;
}

/** Message reçu, tel que listé dans la console d'administration. */
export interface ContactMessage {
  id: string;
  reference: string;
  subject: ContactSubject;
  name: string;
  email: string;
  phone?: string;
  company?: string;
  orderReference?: string;
  message: string;
  receivedAt: string;
  handledAt?: string;
  handledNote?: string;
}

/**
 * Frontière avec identity-service pour la page « Assistance & Contact ».
 * Implémentation HTTP par défaut, comme BillingApi : chargée avec les pages
 * qui s'en servent.
 */
@Injectable({ providedIn: 'root', useFactory: () => inject(HttpContactApi) })
export abstract class ContactApi {
  /** @returns la référence du message, à rappeler au client */
  abstract send(request: ContactRequest): Observable<{ reference: string }>;
  abstract messages(): Observable<ContactMessage[]>;
  abstract markHandled(id: string, note: string): Observable<ContactMessage>;
}

@Injectable({ providedIn: 'root' })
export class HttpContactApi extends ContactApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/contact';

  send(request: ContactRequest): Observable<{ reference: string }> {
    return this.http.post<{ reference: string }>(this.base, request).pipe(catchError(toUserError));
  }

  messages(): Observable<ContactMessage[]> {
    return this.http.get<ContactMessage[]>(`${this.base}/messages`);
  }

  markHandled(id: string, note: string): Observable<ContactMessage> {
    return this.http
      .patch<ContactMessage>(`${this.base}/messages/${encodeURIComponent(id)}/traite`, { note })
      .pipe(catchError(toUserError));
  }
}
