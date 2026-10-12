import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { catchError, map, of, switchMap } from 'rxjs';

import { COMPANY, isToFill } from '../../core/data/company';
import { INVOICE_STATUS_LABELS, Invoice } from '../../core/models/billing';
import { PAYMENT_LABELS } from '../../core/models/commerce';
import { AuthService } from '../../core/services/auth-service';
import { BillingService } from '../../core/services/billing-service';
import { DirhamPipe } from '../pipes/dirham-pipe';
import { dirhamsInWords } from '../utils/amount-in-words';

type Loaded = { invoice: Invoice } | { error: string } | null;

/**
 * Facture imprimable, hors de la coquille du site : « Imprimer » produit la
 * pièce seule, et « Enregistrer en PDF » du navigateur en fait un PDF.
 */
@Component({
  selector: 'app-invoice-page',
  imports: [RouterLink, DirhamPipe],
  templateUrl: './invoice-page.html',
})
export class InvoicePage {
  private readonly route = inject(ActivatedRoute);
  private readonly billing = inject(BillingService);
  protected readonly auth = inject(AuthService);

  protected readonly company = COMPANY;
  protected readonly isToFill = isToFill;
  protected readonly statusLabels = INVOICE_STATUS_LABELS;
  protected readonly paymentLabels = PAYMENT_LABELS;

  private readonly loaded = toSignal(
    this.route.paramMap.pipe(
      map((params) => params.get('id') ?? ''),
      switchMap((id) =>
        this.billing.load(id).pipe(
          map((invoice): Loaded => ({ invoice })),
          catchError((error: HttpErrorResponse) =>
            of<Loaded>({
              error:
                error.status === 404
                  ? 'Facture introuvable, ou rattachée à un autre laboratoire.'
                  : 'Le service de facturation ne répond pas. Réessayez dans un instant.',
            }),
          ),
        ),
      ),
    ),
    { initialValue: null },
  );

  protected readonly invoice = computed(() => {
    const state = this.loaded();
    return state && 'invoice' in state ? state.invoice : null;
  });

  protected readonly error = computed(() => {
    const state = this.loaded();
    return state && 'error' in state ? state.error : null;
  });

  /** « Arrêtée la présente facture à la somme de … », mention d'usage au Maroc. */
  protected readonly amountInWords = computed(() => {
    const invoice = this.invoice();
    return invoice ? dirhamsInWords(invoice.totalTtc) : '';
  });

  /** Affichée par les deux sites : retour à la liste des factures, de la console ou de l'espace client. */
  protected readonly onConsole = this.auth.space === 'console';
  protected readonly backLink = this.onConsole ? '/factures' : '/compte';

  protected print(): void {
    window.print();
  }

  protected percent(rate: number): string {
    return `${Math.round(rate * 100)} %`;
  }
}
