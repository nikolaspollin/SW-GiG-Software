import { DatePipe } from '@angular/common';
import { Component, input } from '@angular/core';
import { Clarification, CLARIFICATION_STATUS } from './clarification-api';

/** The note, the question about it, the reply, and who handled them. */
@Component({
    selector: 'app-clarification-summary',
    imports: [DatePipe],
    template: `
        @let entry = clarification();
        <p>
            <strong>{{ statusLabels[entry.status] }}</strong>
        </p>
        <p>{{ entry.productName }}, Notiz: {{ entry.note }}</p>
        <p class="question">Frage: {{ entry.question }}</p>
        <p>Erstellt von {{ entry.author }}</p>
        @if (entry.sentAt) {
            <p>
                Freigegeben von {{ entry.sentBy }},
                {{ entry.sentAt | date: 'dd.MM.yyyy, HH:mm' }} Uhr
            </p>
        }
        @if (entry.repliedAt) {
            <p class="reply">Antwort: {{ entry.reply }}</p>
            <p>Beantwortet {{ entry.repliedAt | date: 'dd.MM.yyyy, HH:mm' }} Uhr</p>
        }
        @if (entry.confirmedAt) {
            <p>
                Bestätigt von {{ entry.confirmedBy }},
                {{ entry.confirmedAt | date: 'dd.MM.yyyy, HH:mm' }} Uhr
            </p>
        }
    `,
    styles: `
        :host {
            display: block;
            overflow-wrap: anywhere;
        }
        p {
            margin: 0;
        }
        .question,
        .reply {
            white-space: pre-line;
        }
    `,
})
export class ClarificationSummary {
    readonly statusLabels = CLARIFICATION_STATUS;
    readonly clarification = input.required<Clarification>();
}
