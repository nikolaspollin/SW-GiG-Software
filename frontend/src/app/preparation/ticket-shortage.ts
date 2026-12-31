import { Component, computed, input, linkedSignal, output } from '@angular/core';
import { form, FormField, maxLength, pattern, required } from '@angular/forms/signals';
import type { Shortage, ShortageInput, Ticket } from './ticket-api';

@Component({
    selector: 'app-ticket-shortage',
    imports: [FormField],
    template: `
        <details #editor>
            <summary>{{ ticket().shortage ? 'Meldung bearbeiten' : 'Zutat fehlt' }}</summary>
            <form (submit)="$event.preventDefault(); submit(editor)">
                <fieldset [disabled]="disabled()">
                    <legend>Betroffene Positionen</legend>
                    @for (item of fields.items; track $index) {
                        @let line = ticket().items[$index];
                        <label class="item">
                            <input type="checkbox" [formField]="item.selected" />
                            {{ line.quantity }} × {{ line.productName }} {{ line.extras }}
                            {{ line.note }}
                        </label>
                    }
                    <label>Was fehlt? <input [formField]="fields.reason" /></label>
                    <button class="primary" [disabled]="fields().invalid() || !selected().length">
                        {{ ticket().shortage ? 'Änderung senden' : 'Service informieren' }}
                    </button>
                    @if (ticket().shortage; as report) {
                        <button type="button" (click)="withdrawn.emit(report); editor.open = false">
                            Meldung zurückziehen
                        </button>
                    }
                </fieldset>
            </form>
        </details>
    `,
    styles: `
        summary {
            cursor: pointer;
            min-height: 44px;
            align-content: center;
        }
        fieldset,
        label {
            display: grid;
            min-width: 0;
            gap: 0.5rem;
        }
        fieldset {
            margin: 0 0 0.75rem;
            border: 1px solid #9aaa9e;
            border-radius: 0.5rem;
        }
        .item {
            display: flex;
            align-items: center;
        }
        input {
            min-width: 0;
        }
    `,
})
export class TicketShortage {
    readonly ticket = input.required<Ticket>();
    readonly disabled = input.required<boolean>();
    readonly reported = output<ShortageInput>();
    readonly withdrawn = output<Shortage>();

    private readonly source = computed(() => this.ticket(), {
        equal: (a, b) =>
            a.shortage?.id === b.shortage?.id &&
            a.shortage?.version === b.shortage?.version &&
            a.items.length === b.items.length &&
            a.items.every((item, index) => item.orderItemId === b.items[index].orderItemId),
    });
    private readonly draft = linkedSignal(() => {
        const { shortage, items } = this.source();
        return {
            reason: shortage?.reason ?? '',
            items: items.map(({ orderItemId }) => ({
                id: orderItemId,
                selected:
                    shortage?.items.some((i) => i.itemId === orderItemId) ?? items.length === 1,
            })),
        };
    });
    readonly fields = form(this.draft, (path) => {
        required(path.reason);
        pattern(path.reason, /\S/);
        maxLength(path.reason, 500);
    });
    readonly selected = computed(() =>
        this.draft()
            .items.filter((i) => i.selected)
            .map((i) => i.id),
    );

    submit(editor: HTMLDetailsElement) {
        if (this.fields().invalid() || !this.selected().length || this.disabled()) return;
        this.reported.emit({ reason: this.draft().reason.trim(), itemIds: this.selected() });
        editor.open = false;
    }
}
