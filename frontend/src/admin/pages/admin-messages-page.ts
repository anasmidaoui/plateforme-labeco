import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { CONTACT_SUBJECTS, ContactApi, ContactMessage } from '../../core/api/contact-api';

type MessageFilter = 'a-traiter' | 'traites' | 'tous';

/** Messages reçus par la page « Assistance & Contact ». */
@Component({
  selector: 'app-admin-messages-page',
  imports: [FormsModule],
  templateUrl: './admin-messages-page.html',
})
export class AdminMessagesPage {
  private readonly api = inject(ContactApi);

  protected readonly subjectLabels = Object.fromEntries(
    CONTACT_SUBJECTS.map((subject) => [subject.value, subject.label]),
  ) as Record<string, string>;

  protected readonly tabs: { id: MessageFilter; label: string }[] = [
    { id: 'a-traiter', label: 'À traiter' },
    { id: 'traites', label: 'Traités' },
    { id: 'tous', label: 'Tous' },
  ];

  protected readonly messages = signal<ContactMessage[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly filter = signal<MessageFilter>('a-traiter');
  protected readonly opened = signal<string | null>(null);
  protected readonly notes = signal<Partial<Record<string, string>>>({});

  protected readonly counts = computed(() => {
    const all = this.messages();
    const open = all.filter((message) => !message.handledAt).length;
    return { 'a-traiter': open, traites: all.length - open, tous: all.length } as Record<
      MessageFilter,
      number
    >;
  });

  protected readonly filtered = computed(() =>
    this.messages().filter((message) =>
      this.filter() === 'tous'
        ? true
        : this.filter() === 'traites'
          ? !!message.handledAt
          : !message.handledAt,
    ),
  );

  constructor() {
    this.reload();
  }

  protected reload(): void {
    this.loading.set(true);
    this.api.messages().subscribe({
      next: (messages) => {
        this.messages.set(messages);
        this.loading.set(false);
        this.error.set(null);
      },
      error: () => {
        this.loading.set(false);
        this.error.set(
          'identity-service ne répond pas : les messages ne peuvent pas être affichés.',
        );
      },
    });
  }

  protected toggle(id: string): void {
    this.opened.update((current) => (current === id ? null : id));
  }

  protected setNote(id: string, note: string): void {
    this.notes.update((notes) => ({ ...notes, [id]: note }));
  }

  protected markHandled(message: ContactMessage): void {
    this.api.markHandled(message.id, this.notes()[message.id] ?? '').subscribe({
      next: (updated) =>
        this.messages.update((messages) =>
          messages.map((candidate) => (candidate.id === updated.id ? updated : candidate)),
        ),
      error: (error: Error) => this.error.set(error.message),
    });
  }

  /** Répondre ouvre la messagerie, objet pré-rempli avec la référence du message. */
  protected replyLink(message: ContactMessage): string {
    const subject = encodeURIComponent(`Re: votre message ${message.reference} — LabEco Maroc`);
    return `mailto:${message.email}?subject=${subject}`;
  }
}
