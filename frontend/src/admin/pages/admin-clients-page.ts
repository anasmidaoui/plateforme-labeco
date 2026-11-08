import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { DirhamPipe } from '../../shared/pipes/dirham-pipe';
import { AdminClient, AdminClientsApi, OrganizationStatus } from '../api/admin-clients-api';

type ClientFilter = 'tous' | 'actifs' | 'desactives';

const ORG_ROLES: Partial<Record<string, string>> = {
  proprietaire: 'Propriétaire',
  acheteur: 'Acheteur',
  approbateur: 'Approbateur',
  lecteur: 'Lecteur',
};

const ORG_STATUSES: Record<OrganizationStatus, string> = {
  'en-validation': 'Laboratoire en validation',
  active: 'Laboratoire actif',
  suspendue: 'Laboratoire suspendu',
  fermee: 'Laboratoire fermé',
};

/**
 * Comptes clients de la boutique. Désactiver est réversible : le compte ne
 * peut plus se connecter. Supprimer est définitif : le compte, et son
 * laboratoire s'il n'en a plus aucun. Commandes et factures sont conservées.
 */
@Component({
  selector: 'app-admin-clients-page',
  imports: [FormsModule, DirhamPipe],
  templateUrl: './admin-clients-page.html',
})
export class AdminClientsPage {
  private readonly api = inject(AdminClientsApi);

  protected readonly orgRoles = ORG_ROLES;
  protected readonly orgStatuses = ORG_STATUSES;

  protected readonly tabs: { id: ClientFilter; label: string }[] = [
    { id: 'tous', label: 'Tous' },
    { id: 'actifs', label: 'Actifs' },
    { id: 'desactives', label: 'Désactivés' },
  ];

  /** null tant que la liste n'est pas arrivée. */
  protected readonly clients = signal<AdminClient[] | null>(null);
  protected readonly loading = signal(true);
  protected readonly filter = signal<ClientFilter>('tous');
  protected readonly query = signal('');
  /** Compte dont la suppression attend confirmation. */
  protected readonly confirming = signal<string | null>(null);
  /** Compte dont le laboratoire est en cours de validation (formulaire ouvert). */
  protected readonly validating = signal<string | null>(null);
  /** Conditions proposées par défaut, celles des comptes B2B habituels. */
  protected readonly creditLimit = signal(50_000);
  protected readonly paymentTermsDays = signal(30);
  /** Compte en cours de modification : ses boutons sont désactivés. */
  protected readonly busy = signal<string | null>(null);
  protected readonly message = signal<{ kind: 'ok' | 'error'; text: string } | null>(null);

  protected readonly counts = computed(() => {
    const all = this.clients() ?? [];
    const active = all.filter((client) => client.active).length;
    return { tous: all.length, actifs: active, desactives: all.length - active } as Record<
      ClientFilter,
      number
    >;
  });

  protected readonly filtered = computed(() => {
    const needle = this.query().toLowerCase().trim();
    return (this.clients() ?? [])
      .filter((client) =>
        this.filter() === 'tous' ? true : this.filter() === 'actifs' ? client.active : !client.active,
      )
      .filter(
        (client) =>
          !needle ||
          [client.firstName, client.lastName, client.email, client.company, client.ice ?? '', client.city ?? '']
            .join(' ')
            .toLowerCase()
            .includes(needle),
      );
  });

  constructor() {
    this.reload();
  }

  protected reload(): void {
    this.loading.set(true);
    this.api.clients().subscribe({
      next: (clients) => {
        this.clients.set(clients);
        this.loading.set(false);
      },
      error: (error: Error) => {
        this.loading.set(false);
        this.message.set({ kind: 'error', text: error.message });
      },
    });
  }

  protected toggleActive(client: AdminClient): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(client.id);
    this.confirming.set(null);
    this.message.set(null);
    this.api.setActive(client.id, !client.active).subscribe({
      next: (updated) => {
        this.clients.update((list) =>
          (list ?? []).map((candidate) => (candidate.id === updated.id ? updated : candidate)),
        );
        this.message.set({
          kind: 'ok',
          text: updated.active
            ? `Compte ${updated.email} réactivé : il peut de nouveau se connecter.`
            : `Compte ${updated.email} désactivé : il ne peut plus se connecter.`,
        });
        this.busy.set(null);
      },
      error: (error: Error) => {
        this.message.set({ kind: 'error', text: error.message });
        this.busy.set(null);
      },
    });
  }

  protected askDelete(client: AdminClient): void {
    this.message.set(null);
    this.validating.set(null);
    this.confirming.update((current) => (current === client.id ? null : client.id));
  }

  protected askValidation(client: AdminClient): void {
    this.message.set(null);
    this.confirming.set(null);
    this.creditLimit.set(client.creditLimit > 0 ? client.creditLimit : 50_000);
    this.paymentTermsDays.set(client.paymentTermsDays > 0 ? client.paymentTermsDays : 30);
    this.validating.update((current) => (current === client.id ? null : client.id));
  }

  protected validationInvalid(): boolean {
    const credit = this.creditLimit();
    const terms = this.paymentTermsDays();
    return (
      typeof credit !== 'number' || !(credit >= 0) ||
      typeof terms !== 'number' || !Number.isInteger(terms) || terms < 0 || terms > 180
    );
  }

  protected confirmValidation(client: AdminClient): void {
    if (this.busy() || this.validationInvalid()) {
      return;
    }
    this.busy.set(client.id);
    this.message.set(null);
    this.api
      .validateOrganization(client.id, {
        creditLimit: this.creditLimit(),
        paymentTermsDays: this.paymentTermsDays(),
      })
      .subscribe({
        next: (updated) => {
          // Tous les comptes du laboratoire changent : la liste est relue.
          this.validating.set(null);
          this.busy.set(null);
          this.message.set({
            kind: 'ok',
            text: `Laboratoire « ${updated.company} » validé : encours de ${updated.creditLimit.toLocaleString('fr-FR')} DH, paiement à ${updated.paymentTermsDays} jours.`,
          });
          this.reload();
        },
        error: (error: Error) => {
          this.message.set({ kind: 'error', text: error.message });
          this.busy.set(null);
        },
      });
  }

  protected confirmDelete(client: AdminClient): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(client.id);
    this.message.set(null);
    this.api.delete(client.id).subscribe({
      next: (deletion) => {
        this.clients.update((list) => (list ?? []).filter((candidate) => candidate.id !== client.id));
        this.confirming.set(null);
        this.message.set({
          kind: 'ok',
          text: deletion.organizationDeleted
            ? `Compte ${deletion.email} supprimé, ainsi que le laboratoire « ${deletion.company} », qui n'avait plus d'autre compte.`
            : `Compte ${deletion.email} supprimé. Le laboratoire « ${deletion.company} » garde ses autres comptes.`,
        });
        this.busy.set(null);
      },
      error: (error: Error) => {
        this.message.set({ kind: 'error', text: error.message });
        this.busy.set(null);
      },
    });
  }

  protected initials(client: AdminClient): string {
    return `${client.firstName.charAt(0)}${client.lastName.charAt(0)}`.toUpperCase();
  }
}
