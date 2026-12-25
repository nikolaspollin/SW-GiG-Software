import { DatePipe } from '@angular/common';
import { Component, input } from '@angular/core';
import type { Clarification } from './clarification-api';

/** The note, the question about it, and who wrote and sent it. */
@Component({
    selector: 'app-clarification-summary',
    imports: [DatePipe],
    template: `
        @let entry = clarification();
        <p>
            <strong>{{ entry.status === 'SENT' ? 'Gesendet' : 'Entwurf' }}</strong>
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
    `,
    styles: `
        :host {
            display: block;
            overflow-wrap: anywhere;
        }
        p {
            margin: 0;
        }
        .question {
            white-space: pre-line;
        }
    `,
})
export class ClarificationSummary {
    readonly clarification = input.required<Clarification>();
}
