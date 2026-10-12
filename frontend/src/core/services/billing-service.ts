import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { Observable, catchError, tap, throwError } from 'rxjs';

import { BillingApi } from '../api/billing-api';
import { Invoice, Outstanding } from '../models/billing';
import { AuthService } from './auth-service';

/** Factures et encours du compte connecté (toutes, pour l'administration). */
@Injectable({ providedIn: 'root' })
export class BillingService {
  private readonly api = inject(BillingApi);
  private readonly auth = inject(AuthService);

  private readonly invoicesSignal = signal<Invoice[]>([]);
  private readonly outstandingSignal = signal<Outstanding | null>(null);

  readonly invoices = this.invoicesSignal.asReadonly();
  readonly outstanding = this.outstandingSignal.asReadonly();
  /** Vrai si billing-service n'a pas répondu au dernier chargement. */
  readonly unavailable = signal(false);

  /** Facture en vigueur de chaque commande (une facture annulée libère la commande). */
  readonly byOrder = computed(
    () =>
      new Map(
        this.invoicesSignal()
          .filter((invoice) => invoice.status !== 'annulee')
          .map((invoice) => [invoice.orderId, invoice]),
      ),
  );

  constructor() {
    // Comme les commandes : lues connecté seulement, vidées à la déconnexion.
    effect(() => {
      const user = this.auth.user();
      untracked(() => {
        if (user) {
          this.reload();
        } else {
          this.invoicesSignal.set([]);
          this.outstandingSignal.set(null);
        }
      });
    });
  }

  reload(): void {
    this.api.list().subscribe({
      next: (invoices) => {
        this.invoicesSignal.set(invoices);
        this.unavailable.set(false);
      },
      error: () => this.unavailable.set(true),
    });
    this.reloadOutstanding();
  }

  private reloadOutstanding(): void {
    this.api.outstanding().subscribe({
      next: (outstanding) => this.outstandingSignal.set(outstanding),
      error: () => this.outstandingSignal.set(null),
    });
  }

  invoiceById(id: string): Invoice | undefined {
    return this.invoicesSignal().find((invoice) => invoice.id === id);
  }

  /** Facture demandée au serveur : ouverte directement par son lien, elle n'est pas forcément en liste. */
  load(id: string): Observable<Invoice> {
    return this.api.get(id);
  }

  issue(orderId: string): Observable<Invoice> {
    return this.api.issue(orderId).pipe(
      tap((invoice) => {
        this.invoicesSignal.update((invoices) => [invoice, ...invoices]);
        this.reloadOutstanding();
      }),
      catchError((error: HttpErrorResponse) => this.refused(error)),
    );
  }

  markPaid(id: string, reference: string): Observable<Invoice> {
    return this.api.markPaid(id, reference).pipe(
      tap((invoice) => this.replace(invoice)),
      catchError((error: HttpErrorResponse) => this.refused(error)),
    );
  }

  cancel(id: string, reason: string): Observable<Invoice> {
    return this.api.cancel(id, reason).pipe(
      tap((invoice) => this.replace(invoice)),
      catchError((error: HttpErrorResponse) => this.refused(error)),
    );
  }

  private replace(updated: Invoice): void {
    this.invoicesSignal.update((invoices) =>
      invoices.map((invoice) => (invoice.id === updated.id ? updated : invoice)),
    );
    this.reloadOutstanding();
  }

  /**
   * Refus du serveur (déjà facturée, modification concurrente…) : la liste
   * locale n'est plus fiable, on la recharge, et le message du serveur est
   * transmis tel quel à l'écran.
   */
  private refused(error: HttpErrorResponse): Observable<never> {
    this.reload();
    const detail = (error.error as { detail?: unknown } | null)?.detail;
    return throwError(
      () =>
        new Error(
          typeof detail === 'string'
            ? detail
            : 'Le service de facturation ne répond pas. Réessayez dans un instant.',
        ),
    );
  }
}
