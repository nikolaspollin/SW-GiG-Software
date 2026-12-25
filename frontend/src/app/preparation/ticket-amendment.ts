import { Component, input, output } from '@angular/core';
import { StationAmendment } from './ticket-api';

/** A correction by service staff that waits for the decision of the station. */
@Component({
    selector: 'app-ticket-amendment',
    template: `
        <h4>Korrektur von {{ amendment().author }}</h4>
        <p class="lines">{{ amendment().changes }}</p>
        <p>Grund · {{ amendment().reason }}</p>
        <button type="button" class="primary" [disabled]="disabled()" (click)="approved.emit()">
            Korrektur freigeben
        </button>
        <details>
            <summary>Korrektur ablehnen</summary>
            <form (submit)="$event.preventDefault(); rejected.emit(reason.value.trim())">
                <label>
                    Ablehnungsgrund
                    <input #reason required maxlength="500" pattern=".*\\S.*" />
                </label>
                <button class="danger" [disabled]="disabled()">Ablehnung bestätigen</button>
            </form>
        </details>
    `,
    styleUrl: '../shared/styles/management-actions.css',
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
        summary {
            min-height: 44px;
            align-content: center;
            cursor: pointer;
        }
        form,
        label {
            display: grid;
            gap: 0.5rem;
        }
        input {
            min-width: 0;
        }
    `,
})
export class TicketAmendment {
    readonly amendment = input.required<StationAmendment>();
    readonly disabled = input(false);
    readonly approved = output();
    readonly rejected = output<string>();
}
