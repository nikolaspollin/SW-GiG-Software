import { Component, ElementRef, input, linkedSignal, output, viewChild } from '@angular/core';
import { form, FormField, maxLength, required, validate } from '@angular/forms/signals';
import type { Room, RoomFields } from './floor-api';

interface RoomFormValues {
    name: string;
    description: string;
    active: boolean;
}

function toFormValues(room: Room | null): RoomFormValues {
    return { name: room?.name ?? '', description: room?.description ?? '', active: room?.active ?? true };
}

/** Form to create a room or to change its name, description and status. */
@Component({
    selector: 'app-room-editor',
    imports: [FormField],
    templateUrl: './room-editor.html',
    styleUrls: [
        '../shared/styles/management-editor.css',
        '../shared/styles/management-actions.css',
        './floor-editor.css',
    ],
})
export class RoomEditor {
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    readonly initial = input<Room | null>(null);
    readonly busy = input(false);
    readonly serverError = input('');
    readonly saved = output<RoomFields>();
    readonly cancelled = output<void>();

    readonly values = linkedSignal(() => toFormValues(this.initial()));
    readonly roomForm = form(this.values, (path) => {
        required(path.name);
        maxLength(path.name, 80);
        validate(path.name, ({ value }) => (value().trim() ? null : { kind: 'blank' }));
        maxLength(path.description, 255);
    });

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    save(event: Event) {
        event.preventDefault();
        if (this.busy() || this.roomForm().invalid()) return;
        const values = this.values();
        this.saved.emit({
            name: values.name.trim(),
            description: values.description.trim() || null,
            active: values.active,
        });
    }
}
