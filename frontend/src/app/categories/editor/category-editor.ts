import {
    afterRenderEffect,
    Component,
    ElementRef,
    input,
    linkedSignal,
    output,
    viewChild,
} from '@angular/core';
import { applyEach, form, FormField, maxLength, required, validate } from '@angular/forms/signals';
import { ExtraFields } from '../../shared/extras/extra-fields/extra-fields';
import { extraSchema, toExtraRequests } from '../../shared/extras/extra-form';
import type { ExtraFormValues } from '../../shared/extras/extra-models';
import { CategoryRequest, CategoryResponse } from '../api/category-models';

/** Uses the category request shape with editable form values for its extras. */
interface CategoryEditorValues extends Omit<CategoryRequest, 'extras'> {
    extras: ExtraFormValues[];
}

@Component({
    selector: 'app-category-editor',
    imports: [ExtraFields, FormField],
    templateUrl: './category-editor.html',
    styleUrl: '../../shared/styles/management-editor.css',
})

export class CategoryEditor {
    readonly initial = input<CategoryResponse | null>(null);
    readonly busy = input(false);
    readonly serverError = input('');
    readonly saved = output<CategoryRequest>();
    readonly cancelled = output<void>();
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    readonly attempted = linkedSignal({ source: this.initial, computation: () => false });

    // Reinitialize when a different category is selected
    readonly values = linkedSignal<CategoryEditorValues>(() => {
        const category = this.initial();

        return {
            displayName: category?.displayName ?? '',
            internalName: category?.internalName ?? '',
            lifecycleStatus: category?.lifecycleStatus === 'ACTIVE' ? 'ACTIVE' : 'DRAFT',
            // Form needs to work with extra array copy
            extras: category?.extras.map((extra) => ({ ...extra })) ?? [],
        };
    });

    // Form state & validation
    readonly fields = form(this.values, (path) => {
        required(path.displayName);
        maxLength(path.displayName, 255);
        validate(path.displayName, ({ value }) => (value().trim() ? null : { kind: 'blank' }));

        required(path.internalName);
        maxLength(path.internalName, 255);
        validate(path.internalName, ({ value }) => (value().trim() ? null : { kind: 'blank' }));

        validate(path.lifecycleStatus, ({ value }) =>
            ['DRAFT', 'ACTIVE'].includes(value()) ? null : { kind: 'status' },
        );

        applyEach(path.extras, extraSchema);
    });

    constructor() {
        afterRenderEffect(() => {
            this.initial();
            this.heading().nativeElement.focus();
        });
    }

    // Emit a request only
    // Parent page handles HTTP calls and duplicate-name handling.
    submit(event: Event) {
        event.preventDefault();
        this.attempted.set(true);

        if (
            this.busy() ||
            this.initial()?.lifecycleStatus === 'ARCHIVED' ||
            this.fields().invalid()
        )
            return;

        const values = this.values();
        // Output to parent page
        this.saved.emit({
            displayName: values.displayName.trim(),
            internalName: values.internalName.trim(),
            lifecycleStatus: values.lifecycleStatus,
            extras: toExtraRequests(values.extras),
        });
    }
}
