import {
    afterNextRender,
    Component,
    computed,
    ElementRef,
    input,
    linkedSignal,
    output,
    viewChild,
} from '@angular/core';
import {
    applyEach,
    FieldTree,
    form,
    FormField,
    max,
    maxLength,
    min,
    pattern,
    required,
    validate,
} from '@angular/forms/signals';
import type { Order } from '../order/order-api';
import type { Amendment, AmendmentInput } from './amendment-api';

/** Changes quantities and notes of a submitted order, or edits an amendment that is still pending. */
@Component({
    selector: 'app-amendment-editor',
    imports: [FormField],
    template: `
        <form (submit)="submit($event)" novalidate>
            <h4 tabindex="-1" #heading>
                {{ amendment() ? 'Korrektur bearbeiten' : 'Bestellung korrigieren' }}
            </h4>
            <p>Menge 0 entfernt eine Position.</p>
            @for (item of fields.items; track $index) {
                <fieldset>
                    <legend>{{ order().items[$index].name }}</legend>
                    <label>
                        Menge
                        <input
                            type="number"
                            [formField]="item.quantity"
                            [attr.aria-invalid]="showError(item.quantity)"
                            [attr.aria-describedby]="
                                showError(item.quantity) ? 'quantity-error-' + $index : null
                            "
                        />
                    </label>
                    @if (showError(item.quantity)) {
                        <p class="error" [id]="'quantity-error-' + $index" role="alert">
                            Bitte gib eine ganze Zahl von 0 bis 99 ein.
                        </p>
                    }
                    <label class="note">Notiz <input [formField]="item.note" /></label>
                </fieldset>
            }
            <label>
                Grund
                <input
                    [formField]="fields.reason"
                    [attr.aria-invalid]="showError(fields.reason)"
                    [attr.aria-describedby]="showError(fields.reason) ? 'reason-error' : null"
                />
            </label>
            @if (showError(fields.reason)) {
                <p class="error" id="reason-error" role="alert">Bitte gib einen Grund an.</p>
            }
            <div class="actions">
                <button type="submit" class="primary" [disabled]="!canSave()">
                    Korrektur speichern
                </button>
                <button type="button" (click)="cancelled.emit()" [disabled]="busy()">
                    Abbrechen
                </button>
            </div>
        </form>
    `,
    styleUrl: '../shared/styles/management-actions.css',
    styles: `
        form {
            display: grid;
            gap: 0.75rem;
            margin: 1rem 0;
            padding: 1rem;
            border: 2px solid #476357;
            border-radius: 0.6rem;
            background: white;
        }
        h4,
        p {
            margin: 0;
        }
        fieldset {
            display: flex;
            flex-wrap: wrap;
            gap: 0.75rem;
            min-width: 0;
            margin: 0;
            padding: 0;
            border: 0;
        }
        legend {
            padding: 0;
            font-weight: 600;
            overflow-wrap: anywhere;
        }
        label {
            display: grid;
            gap: 0.25rem;
        }
        .note {
            flex: 1 1 12rem;
        }
        fieldset .error {
            flex-basis: 100%;
        }
    `,
})
export class AmendmentEditor {
    readonly order = input.required<Order>();
    readonly amendment = input<Amendment | null>(null);
    readonly busy = input(false);
    readonly saved = output<AmendmentInput>();
    readonly cancelled = output<void>();

    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    readonly values = linkedSignal(() => ({
        reason: this.amendment()?.reason ?? '',
        items: this.order().items.map((item) => {
            const { quantity, note } =
                this.amendment()?.changes.find((change) => change.itemId === item.id) ?? item;
            return { quantity, note };
        }),
    }));
    readonly fields = form(this.values, (path) => {
        required(path.reason);
        pattern(path.reason, /\S/);
        maxLength(path.reason, 500);
        applyEach(path.items, (item) => {
            required(item.quantity);
            min(item.quantity, 0);
            max(item.quantity, 99);
            validate(item.quantity, ({ value }) =>
                Number.isInteger(value()) ? null : { kind: 'integer' },
            );
            maxLength(item.note, 500);
        });
    });
    private readonly changes = computed(() =>
        this.order()
            .items.map((item, index) => ({ item, ...this.values().items[index] }))
            .filter(({ item, quantity, note }) => quantity !== item.quantity || note !== item.note)
            .map(({ item, quantity, note }) => ({ itemId: item.id, quantity, note })),
    );
    readonly canSave = computed(
        () => !this.busy() && this.fields().valid() && this.changes().length > 0,
    );

    constructor() {
        afterNextRender(() => this.heading().nativeElement.focus());
    }

    showError(field: FieldTree<unknown>) {
        return field().touched() && field().invalid();
    }

    submit(event: Event) {
        event.preventDefault();
        if (this.canSave()) {
            this.saved.emit({ reason: this.values().reason, changes: this.changes() });
        }
    }
}
