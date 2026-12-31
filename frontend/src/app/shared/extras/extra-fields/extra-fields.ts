import {
    afterNextRender,
    Component,
    ElementRef,
    inject,
    Injector,
    input,
    viewChild,
    viewChildren,
} from '@angular/core';
import { FormField, type FieldTree } from '@angular/forms/signals';
import type { ExtraFormValues } from '../extra-models';

/** Edits the parent form's own extras so they are saved together with its other fields. */
@Component({
    selector: 'app-extra-fields',
    imports: [FormField],
    templateUrl: './extra-fields.html',
    styleUrls: ['../../styles/management-editor.css', './extra-fields.css'],
})

export class ExtraFields {
    // Pass the parent form's extras FieldTree so edits update its values and use its validation.
    readonly fields = input.required<FieldTree<ExtraFormValues[]>>();
    readonly title = input('Extras');
    readonly busy = input(false);
    readonly attempted = input(false);

    private readonly injector = inject(Injector);
    private readonly names = viewChildren<ElementRef<HTMLInputElement>>('extraName');
    private readonly addButton = viewChild.required<ElementRef<HTMLButtonElement>>('addButton');

    protected showError(field: FieldTree<unknown>): boolean {
        return field().invalid() && (field().touched() || this.attempted());
    }

    protected addExtra() {
        // Use the field handle to append a blank extra to the array in the parent's values signal.
        this.fields()().value.update((extras) => [
            ...extras,
            { id: null, name: '', surcharge: null, maximumQuantity: 1 },
        ]);
        afterNextRender(() => this.names().at(-1)?.nativeElement.focus(), {
            injector: this.injector,
        });
    }

    protected removeExtra(index: number) {
        // Use the field handle to remove this extra from the array in the parent's values signal.
        this.fields()().value.update((extras) =>
            extras.filter((_, position) => position !== index),
        );

        afterNextRender(
            () => (this.names()[index]?.nativeElement ?? this.addButton().nativeElement).focus(),
            { injector: this.injector },
        );
    }
}
