import { NgTemplateOutlet } from '@angular/common';
import {
    afterRenderEffect,
    Component,
    computed,
    ElementRef,
    input,
    linkedSignal,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { form, FormField } from '@angular/forms/signals';
import type { CategoryResponse } from '../../categories/api/category-models';
import { STATUS_LABELS } from '../../shared/lifecycle-status';
import type {
    MenuCategoryRequest,
    MenuCategoryResponse,
    MenuCategoryUpdateRequest,
} from '../api/menu-category-models';
import {
    endsNextDay,
    formatTime,
    timeInSeconds,
    type MenuResponse,
    type ServingTimeWindow,
} from '../api/menu-models';

interface AssignmentValues {
    displayOrder: number | null;
    startTime: string;
    endTime: string;
}

interface NewAssignment extends AssignmentValues {
    category: CategoryResponse;
}

const incompleteAssignment =
    'Gib eine ganze Position und bei einem eigenen Zeitfenster Beginn und Ende ein.';

// Assignment validation & request builder
function toRequest(values: AssignmentValues): MenuCategoryUpdateRequest | null {
    const { displayOrder, startTime, endTime } = values;

    if (
        displayOrder === null ||
        !Number.isInteger(displayOrder) ||
        Boolean(startTime) !== Boolean(endTime)
    )
        return null;

    return { displayOrder, servingTimeWindow: startTime ? { startTime, endTime } : null };
}

// The time input and the API can represent the same time with different precision.
function timeKey(time: string): string {
    const [whole, fraction = ''] = time.split('.');
    return `${whole.length === 5 ? whole + ':00' : whole}.${fraction.padEnd(9, '0')}`;
}

function sameWindow(before: ServingTimeWindow | null, after: ServingTimeWindow | null): boolean {
    if (!before || !after) return before === after;
    return (
        timeKey(before.startTime) === timeKey(after.startTime) &&
        timeKey(before.endTime) === timeKey(after.endTime)
    );
}

@Component({
    selector: 'app-menu-category-editor',
    imports: [FormField, NgTemplateOutlet],
    templateUrl: './menu-category-editor.html',
    styleUrls: [
        '../../shared/styles/management-editor.css',
        '../../shared/styles/management-actions.css',
        './menu-category-editor.css',
    ],
})

export class MenuCategoryEditor {
    readonly menu = input.required<MenuResponse>();
    // Existing category assignments to target menu
    readonly assignments = input.required<readonly MenuCategoryResponse[]>();
    // All available categories (including those already assigned to the menu)
    readonly categories = input.required<readonly CategoryResponse[]>();
    readonly busy = input(false);
    readonly loading = input(false);
    readonly loadError = input('');
    readonly serverError = input('');

    readonly added = output<MenuCategoryRequest[]>();
    readonly updated = output<{ assignmentId: string; request: MenuCategoryUpdateRequest }>();
    // Parent page needs to feed delete dialog with this output
    readonly removeRequested = output<MenuCategoryResponse>();
    readonly closed = output<void>();
    readonly retryRequested = output<void>();

    protected readonly statusLabels = STATUS_LABELS;
    protected readonly readonlyMenu = computed(() => this.menu().lifecycleStatus === 'ARCHIVED');
    protected readonly blocked = computed(
        () => this.busy() || this.loading() || Boolean(this.loadError()) || this.readonlyMenu(),
    );
    // Contains ids of the assigned categories
    private readonly assignedIds = computed(
        () => new Set(this.assignments().map(({ category }) => category.id)),
    );
    // Contains categories that are not yet assigned to the menu and not archived
    protected readonly availableCategories = computed(() =>
        this.categories()
            .filter(
                (category) =>
                    category.lifecycleStatus !== 'ARCHIVED' && !this.assignedIds().has(category.id),
            )
            .sort(
                (a, b) =>
                    a.displayName.localeCompare(b.displayName, 'de') ||
                    a.internalName.localeCompare(b.internalName, 'de'),
            ),
    );
    // Stores data of the newly added categories
    private readonly newValues = signal<NewAssignment[]>([]);
    protected readonly newFields = form(this.newValues);
    // Contains ids of the categories selected for assignment to the target menu
    protected readonly selectedIds = computed(
        () => new Set(this.newValues().map(({ category }) => category.id)),
    );
    protected readonly newRows = this.newValues.asReadonly();
    protected readonly addError = signal('');

    // Contains the assignment selected for the assignment sub-editor
    private readonly editSelection = signal<MenuCategoryResponse | null>(null);
    // Rechecks on access if selected assignment still exists
    protected readonly editing = computed(() => {
        const selected = this.editSelection();

        return selected && this.assignments().some(({ id }) => id === selected.id)
            ? selected
            : null;
    });
    // Data basis for currently edited assignment & changes from the ui through the form
    private readonly editValues = linkedSignal<AssignmentValues>(() => {
        // Needs to refetch the current values, when the edited assignment changes
        const assignment = this.editing();
        return {
            displayOrder: assignment?.displayOrder ?? null,
            startTime: assignment?.servingTimeWindow?.startTime ?? '',
            endTime: assignment?.servingTimeWindow?.endTime ?? '',
        };
    });
    protected readonly editFields = form(this.editValues);
    protected readonly editError = signal('');

    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    private readonly editForm = viewChild<ElementRef<HTMLFormElement>>('editForm');

    constructor() {
        afterRenderEffect(() => {
            this.menu().id;
            const firstEditInput = this.editForm()?.nativeElement.querySelector('input');

            if (firstEditInput) firstEditInput.focus();
            else this.focusHeading();
        });
    }

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    resetAddForm() {
        this.newValues.set([]);
        this.addError.set('');
    }

    resetEditForm() {
        this.editSelection.set(null);
        this.editError.set('');
    }

    // Formatting helper / wrapper
    protected categoryLabel(category: CategoryResponse) {
        return `${category.displayName} (${category.internalName})`;
    }

    protected windowLabel(window: ServingTimeWindow) {
        const menuStart = this.menu().servingTimeWindow.startTime;
        const startsNextDay = timeInSeconds(window.startTime) < timeInSeconds(menuStart);

        const dayLabel = startsNextDay
            ? ' · am Folgetag'
            : endsNextDay(window)
              ? ' · bis zum Folgetag'
              : '';

        return `${formatTime(window.startTime)} – ${formatTime(window.endTime)} Uhr${dayLabel}`;
    }

    // Add / remove assignment of category to / from the target menu
    protected toggleCategory(category: CategoryResponse, event: Event) {
        if (this.blocked())
            return;

        if ((event.target as HTMLInputElement).checked) {
            if (this.selectedIds().has(category.id))
                return;

            const displayOrder =
                // Get maximum display order from existing assignments and draft
                Math.max(
                    0,
                    ...this.assignments().map((assignment) => assignment.displayOrder),
                    ...this.newValues().map((row) => row.displayOrder ?? 0),
                ) + 1;
            // Add new assignment to draft
            this.newValues.update((rows) => [
                ...rows,
                { category, displayOrder, startTime: '', endTime: '' },
            ]);
        } else {
            // Remove category assignment from assignment draft
            this.discardDraft(category.id);
        }
    }

    protected discardDraft(id: string) {
        if (this.blocked())
            return;

        this.newValues.update((rows) =>
            rows.filter(
                ({ category }) => category.id !== id
            )
        );
        this.addError.set('');
    }

    // Add new categories to the target menu
    protected submitAdd(event: Event) {
        event.preventDefault();
        if (this.blocked())
            return;

        this.addError.set('');
        const batch: MenuCategoryRequest[] = [];

        for (const row of this.newValues()) {
            const request = toRequest(row);

            if (!request) {
                this.addError.set(incompleteAssignment);
                return;
            }

            batch.push({ categoryId: row.category.id, ...request });
        }

        // Send to parent page for api call
        if (batch.length > 0) this.added.emit(batch);
    }

    // Set selected assignment as target edit object
    protected startEdit(assignment: MenuCategoryResponse) {
        if (this.blocked())
            return;

        this.editError.set('');
        this.editSelection.set(assignment);
    }

    protected cancelEdit() {
        if (!this.busy())
            this.resetEditForm();
    }

    protected submitEdit(event: Event) {
        event.preventDefault();
        // Contains the old assignment state selected for editing, without the new changes currently in the form
        const assignment = this.editing();

        if (this.blocked() || !assignment)
            return;

        // Validate values before sending the api call
        const request = toRequest(this.editValues());

        if (!request) {
            this.editError.set(incompleteAssignment);
            return;
        }

        this.editError.set('');

        // Don't send PUT request if no changes were made
        if (
            assignment.displayOrder === request.displayOrder &&
            sameWindow(assignment.servingTimeWindow, request.servingTimeWindow)
        ) {
            this.resetEditForm();
            return;
        }

        this.updated.emit({ assignmentId: assignment.id, request });
    }
}
