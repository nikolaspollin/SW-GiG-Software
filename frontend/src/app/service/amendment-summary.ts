import { DatePipe } from '@angular/common';
import { Component, computed, input } from '@angular/core';
import { Amendment, AMENDMENT_STATUS } from './amendment-api';

const ACTIONS = {
    CREATED: 'erstellt',
    EDITED: 'bearbeitet',
    APPROVED: 'freigegeben',
    REJECTED: 'abgelehnt',
    APPLIED: 'übernommen',
    CANCELLED: 'zurückgezogen',
};

/** What an amendment changes, why, and who worked on it. */
@Component({
    selector: 'app-amendment-summary',
    imports: [DatePipe],
    template: `
        <p>
            <strong>{{ status() }}</strong>
        </p>
        <p class="lines">{{ latest().details }}</p>
        <p>Grund: {{ amendment().reason }}</p>
        @if (amendment().status === 'REJECTED') {
            <p>Ablehnungsgrund: {{ latest().reason }}</p>
        }
        <details>
            <summary>Verlauf</summary>
            <ol>
                @for (event of amendment().history; track $index) {
                    <li>
                        {{ event.at | date: 'dd.MM.yyyy, HH:mm' }} Uhr:
                        {{ actions[event.action] }} von {{ event.author }}
                        <p class="lines">{{ event.details }}</p>
                        <p>Grund: {{ event.reason }}</p>
                    </li>
                }
            </ol>
        </details>
    `,
    styles: `
        :host {
            display: block;
            overflow-wrap: anywhere;
        }
        p {
            margin: 0;
        }
        .lines {
            white-space: pre-line;
        }
        summary {
            min-height: 44px;
            align-content: center;
            cursor: pointer;
        }
    `,
})
export class AmendmentSummary {
    readonly amendment = input.required<Amendment>();
    readonly status = computed(() => AMENDMENT_STATUS[this.amendment().status]);
    readonly latest = computed(() => this.amendment().history.at(-1)!);
    readonly actions = ACTIONS;
}
