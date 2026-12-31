import { Component, input, output } from '@angular/core';
import { StationAmendment } from './ticket-api';
import { TicketReason } from './ticket-reason';

/** A correction by service staff that waits for the decision of the station. */
@Component({
    selector: 'app-ticket-amendment',
    imports: [TicketReason],
    template: `
        <h4>Korrektur von {{ amendment().author }}</h4>
        <p class="lines">{{ amendment().changes }}</p>
        <p>Grund · {{ amendment().reason }}</p>
        <button type="button" class="primary" [disabled]="disabled()" (click)="approved.emit()">
            Korrektur freigeben
        </button>
        <app-ticket-reason
            summary="Korrektur ablehnen"
            label="Ablehnungsgrund"
            action="Ablehnung bestätigen"
            [danger]="true"
            [disabled]="disabled()"
            (confirmed)="rejected.emit($event)"
        />
    `,
    styles: `
        :host {
            display: block;
            margin: 0.75rem 0;
            padding-left: 0.75rem;
            border-left: 3px solid #9c4b00;
        }
        h4,
        p {
            margin: 0 0 0.5rem;
        }
        .lines {
            white-space: pre-line;
        }
    `,
})
export class TicketAmendment {
    readonly amendment = input.required<StationAmendment>();
    readonly disabled = input(false);
    readonly approved = output();
    readonly rejected = output<string>();
}
