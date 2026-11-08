import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError } from 'rxjs';

import { toUserErrorWith } from '../../core/api/auth-api';

export type OrganizationStatus = 'en-validation' | 'active' | 'suspendue' | 'fermee';

/** Compte client tel que listé par identity-service. */
export interface AdminClient {
  /** Identifiant public (UUID). */
  id: string;
  email: string;
  firstName: string;
  lastName: string;
  phone?: string;
  jobTitle?: string;
  orgRole?: string;
  company: string;
  ice?: string;
  city?: string;
  organizationStatus: OrganizationStatus;
  /** Encours autorisé au laboratoire, en DH HT ; 0 tant qu'il n'est pas validé. */
  creditLimit: number;
  /** Délai de paiement accordé, en jours. */
  paymentTermsDays: number;
  /** Comptes du même laboratoire, celui-ci compris. */
  organizationMembers: number;
  active: boolean;
  createdAt: string;
  lastLoginAt?: string;
}

/** Conditions accordées au laboratoire à sa validation. */
export interface OrganizationValidation {
  creditLimit: number;
  paymentTermsDays: number;
}

export interface ClientDeletion {
  email: string;
  company: string;
  /** Le laboratoire n'avait plus aucun compte : supprimé aussi. */
  organizationDeleted: boolean;
}

/** Frontière avec identity-service pour la page « Clients » de la console. */
export abstract class AdminClientsApi {
  abstract clients(): Observable<AdminClient[]>;
  abstract setActive(id: string, active: boolean): Observable<AdminClient>;
  /** Le laboratoire du client passe « actif », avec son encours et son délai de paiement. */
  abstract validateOrganization(id: string, validation: OrganizationValidation): Observable<AdminClient>;
  /** Définitif : le compte, et son laboratoire s'il n'en a plus aucun. */
  abstract delete(id: string): Observable<ClientDeletion>;
}

const clientsError = toUserErrorWith(
  "identity-service ne répond pas : le compte client n'a pas été modifié.",
);

@Injectable()
export class HttpAdminClientsApi extends AdminClientsApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/identity/admin/clients';

  clients(): Observable<AdminClient[]> {
    return this.http.get<AdminClient[]>(this.base).pipe(
      catchError(toUserErrorWith('identity-service ne répond pas : les comptes clients ne peuvent pas être affichés.')),
    );
  }

  setActive(id: string, active: boolean): Observable<AdminClient> {
    return this.http
      .patch<AdminClient>(`${this.base}/${encodeURIComponent(id)}/active`, { active })
      .pipe(catchError(clientsError));
  }

  validateOrganization(id: string, validation: OrganizationValidation): Observable<AdminClient> {
    return this.http
      .post<AdminClient>(`${this.base}/${encodeURIComponent(id)}/organization/validation`, validation)
      .pipe(catchError(clientsError));
  }

  delete(id: string): Observable<ClientDeletion> {
    return this.http
      .delete<ClientDeletion>(`${this.base}/${encodeURIComponent(id)}`)
      .pipe(catchError(clientsError));
  }
}
