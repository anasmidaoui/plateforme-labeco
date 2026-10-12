import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { Invoice, Outstanding } from '../models/billing';

/**
 * Frontière avec billing-service. Un client ne reçoit que les factures de son
 * laboratoire (d'après son jeton) ; émettre, encaisser et annuler sont
 * réservés à l'administration.
 *
 * Implémentation HTTP par défaut, déclarée ici plutôt que dans app.config :
 * seules des pages chargées à la demande s'en servent, le code n'alourdit
 * donc pas le chargement initial. Un test la remplace comme les autres.
 */
@Injectable({ providedIn: 'root', useFactory: () => inject(HttpBillingApi) })
export abstract class BillingApi {
  abstract list(): Observable<Invoice[]>;
  abstract get(id: string): Observable<Invoice>;
  abstract outstanding(): Observable<Outstanding>;
  abstract issue(orderId: string): Observable<Invoice>;
  /** @param reference référence du règlement (virement, chèque…) */
  abstract markPaid(id: string, reference: string): Observable<Invoice>;
  abstract cancel(id: string, reason: string): Observable<Invoice>;
}

@Injectable({ providedIn: 'root' })
export class HttpBillingApi extends BillingApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/invoices';

  list(): Observable<Invoice[]> {
    return this.http.get<Invoice[]>(this.base);
  }

  get(id: string): Observable<Invoice> {
    return this.http.get<Invoice>(`${this.base}/${encodeURIComponent(id)}`);
  }

  outstanding(): Observable<Outstanding> {
    return this.http.get<Outstanding>(`${this.base}/encours`);
  }

  issue(orderId: string): Observable<Invoice> {
    return this.http.post<Invoice>(this.base, { orderId: Number(orderId) });
  }

  markPaid(id: string, reference: string): Observable<Invoice> {
    return this.http.patch<Invoice>(`${this.base}/${encodeURIComponent(id)}/status`, {
      status: 'payee',
      note: reference,
    });
  }

  cancel(id: string, reason: string): Observable<Invoice> {
    return this.http.patch<Invoice>(`${this.base}/${encodeURIComponent(id)}/status`, {
      status: 'annulee',
      note: reason,
    });
  }
}
