import {
    Component,
    computed,
    ElementRef,
    input,
    linkedSignal,
    output,
    viewChild,
} from '@angular/core';
import { form, FormField, max, min, required, validate } from '@angular/forms/signals';
import type { DiningSession, TableOption } from './dining-api';

interface SessionFormValues {
    tableId: string;
    guestCount: number;
}

export interface SessionSave {
    tableId: string;
    guestCount: number;
}

/** Form to seat guests at a table or to change the number of guests of an open session. */
@Component({
    selector: 'app-session-editor',
    imports: [FormField],
    templateUrl: './session-editor.html',
    styleUrls: [
        '../shared/styles/management-editor.css',
        '../shared/styles/management-actions.css',
        './dining-editor.css',
    ],
})
export class SessionEditor {
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    readonly initial = input<DiningSession | null>(null);
    readonly tables = input<TableOption[]>([]);
    readonly busy = input(false);
    readonly serverError = input('');
    readonly saved = output<SessionSave>();
    readonly cancelled = output<void>();

    readonly values = linkedSignal<SessionFormValues>(() => {
        const session = this.initial();
        return { tableId: session?.tableId ?? '', guestCount: session?.guestCount ?? 2 };
    });
    // The seats of the chosen table limit the guest count, like the backend check.
    readonly seats = computed(() => {
        const session = this.initial();
        if (session) return session.tableCapacity;
        return this.tables().find((table) => table.id === this.values().tableId)?.capacity ?? 20;
    });
    readonly sessionForm = form(this.values, (path) => {
        required(path.tableId);
        required(path.guestCount);
        min(path.guestCount, 1);
        max(path.guestCount, () => this.seats());
        validate(path.guestCount, ({ value }) =>
            Number.isInteger(value()) ? null : { kind: 'wholeNumber' },
        );
    });

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    save(event: Event) {
        event.preventDefault();
        if (this.busy() || this.sessionForm().invalid()) return;
        this.saved.emit({ ...this.values() });
    }
}
