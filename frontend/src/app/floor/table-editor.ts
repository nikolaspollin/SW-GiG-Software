import { Component, ElementRef, input, linkedSignal, output, viewChild } from '@angular/core';
import { form, FormField, max, maxLength, min, required, validate } from '@angular/forms/signals';
import type { DiningTable, Room, TableFields } from './floor-api';

interface TableFormValues {
    roomId: string;
    label: string;
    capacity: number;
    active: boolean;
}

export interface TableSave {
    roomId: string;
    fields: TableFields;
}

/** Form to create a table in a room or to change its label, seats and status. */
@Component({
    selector: 'app-table-editor',
    imports: [FormField],
    templateUrl: './table-editor.html',
    styleUrls: [
        '../shared/styles/management-editor.css',
        '../shared/styles/management-actions.css',
        './floor-editor.css',
    ],
})
export class TableEditor {
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    readonly initial = input<DiningTable | null>(null);
    // Rooms a new table can be placed in; an existing table keeps its room.
    readonly rooms = input<Room[]>([]);
    readonly preselectedRoomId = input('');
    readonly busy = input(false);
    readonly serverError = input('');
    readonly saved = output<TableSave>();
    readonly cancelled = output<void>();

    readonly values = linkedSignal<TableFormValues>(() => {
        const table = this.initial();
        return {
            roomId: table?.roomId ?? this.preselectedRoomId(),
            label: table?.label ?? '',
            capacity: table?.capacity ?? 4,
            active: table?.active ?? true,
        };
    });
    readonly tableForm = form(this.values, (path) => {
        required(path.roomId);
        required(path.label);
        maxLength(path.label, 20);
        validate(path.label, ({ value }) => (value().trim() ? null : { kind: 'blank' }));
        required(path.capacity);
        min(path.capacity, 1);
        max(path.capacity, 20);
        validate(path.capacity, ({ value }) =>
            Number.isInteger(value()) ? null : { kind: 'wholeNumber' },
        );
    });

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    save(event: Event) {
        event.preventDefault();
        if (this.busy() || this.tableForm().invalid()) return;
        const values = this.values();
        this.saved.emit({
            roomId: values.roomId,
            fields: { label: values.label.trim(), capacity: values.capacity, active: values.active },
        });
    }
}
