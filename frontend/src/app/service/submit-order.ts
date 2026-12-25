import { Component, computed, input, output, signal } from '@angular/core';
import { email, form, FormField, maxLength, required } from '@angular/forms/signals';

/** Sends the draft as an order, with a confirmation by email if the guest wants one. */
@Component({
    selector: 'app-submit-order',
    imports: [FormField],
    template: `
        <form (submit)="submit($event)" novalidate>
            <label class="receipt">
                <input type="checkbox" [formField]="fields.receipt" />
                Bestätigung per E-Mail senden
            </label>
            @if (values().receipt) {
                <label>
                    E-Mail-Adresse des Gastes
                    <input
                        type="email"
                        autocomplete="off"
                        [formField]="fields.email"
                        [attr.aria-invalid]="showError()"
                        aria-describedby="receipt-email-error"
                    />
                </label>
                <p id="receipt-email-error" class="error" aria-live="polite">
                    {{ showError() ? 'Bitte gib eine gültige E-Mail-Adresse ein.' : '' }}
                </p>
            }
            <button type="submit" class="primary" [disabled]="disabled() || !valid()">
                Bestellung abschicken
            </button>
        </form>
    `,
    styles: `
        form {
            display: grid;
            gap: 0.75rem;
            justify-items: start;
            margin-top: 1rem;
        }
        label:not(.receipt) {
            display: grid;
            gap: 0.25rem;
            width: 100%;
        }
        .receipt {
            display: flex;
            align-items: center;
            gap: 0.5rem;
            min-height: 44px;
        }
        p {
            margin: 0;
        }
    `,
})
export class SubmitOrder {
    readonly disabled = input(false);
    // The guest's email address, or null without a confirmation
    readonly submitted = output<string | null>();

    readonly values = signal({ receipt: false, email: '' });
    readonly fields = form(this.values, (path) => {
        required(path.email);
        email(path.email);
        maxLength(path.email, 254);
    });
    // The address only matters while a confirmation is wanted.
    readonly valid = computed(() => !this.values().receipt || this.fields.email().valid());
    readonly showError = computed(() => this.fields.email().touched() && !this.valid());

    submit(event: Event) {
        event.preventDefault();
        if (this.disabled() || !this.valid()) return;
        const { receipt, email } = this.values();
        this.submitted.emit(receipt ? email : null);
    }

    // The next order can be for other guests, so the address must not stay in the form.
    reset() {
        this.fields().reset({ receipt: false, email: '' });
    }
}
