import { Component, input, linkedSignal, output } from '@angular/core';
import { form, FormField } from '@angular/forms/signals';
import { changeReason } from '../order/change-reason';

@Component({
    selector: 'app-ticket-reason',
    imports: [FormField],
    template: `
        <details>
            <summary>{{ summary() }}</summary>
            <form (submit)="$event.preventDefault(); submit()">
                <label>{{ label() }} <input [formField]="field" /></label>
                <button [class.danger]="danger()" [disabled]="disabled()">{{ action() }}</button>
            </form>
        </details>
    `,
    styleUrls: ['../shared/styles/management-actions.css', './ticket-form.css'],
})
export class TicketReason {
    readonly summary = input.required<string>();
    readonly label = input.required<string>();
    readonly action = input.required<string>();
    readonly disabled = input.required<boolean>();
    readonly danger = input(false);
    readonly confirmed = output<string>();

    private readonly reason = linkedSignal({ source: this.action, computation: () => '' });
    readonly field = form(this.reason, changeReason);

    submit() {
        if (this.field().valid() && !this.disabled()) this.confirmed.emit(this.reason().trim());
    }
}
