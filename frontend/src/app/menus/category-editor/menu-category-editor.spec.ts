import { type ComponentFixture, TestBed } from '@angular/core/testing';
import type { CategoryResponse } from '../../categories/api/category-models';
import type { MenuCategoryResponse } from '../api/menu-category-models';
import type { MenuResponse } from '../api/menu-models';
import { MenuCategoryEditor } from './menu-category-editor';

// Use an overnight menu so the test data can include times on the following day.
const menu: MenuResponse = {
    id: 'menu-1',
    name: 'Abendkarte',
    lifecycleStatus: 'ACTIVE',
    servingDays: { regularDays: ['FRIDAY'] },
    servingTimeWindow: { startTime: '18:00', endTime: '02:00' },
};

// These two categories share a display name and are distinguished by their internal names.
const starters = {
    id: 'category-1',
    displayName: 'Empfehlungen',
    internalName: 'empfehlungen-kalt',
    lifecycleStatus: 'ACTIVE',
    extras: [],
} satisfies CategoryResponse;
const desserts = {
    id: 'category-2',
    displayName: 'Empfehlungen',
    internalName: 'empfehlungen-suess',
    lifecycleStatus: 'DRAFT',
    extras: [],
} satisfies CategoryResponse;
const drinks = {
    id: 'category-3',
    displayName: 'Getränke',
    internalName: 'getraenke',
    lifecycleStatus: 'ACTIVE',
    extras: [],
} satisfies CategoryResponse;
const archive = {
    id: 'category-4',
    displayName: 'Saisonale Gerichte',
    internalName: 'saisonal',
    lifecycleStatus: 'ARCHIVED',
    extras: [],
} satisfies CategoryResponse;

// The existing assignments cover inherited menu hours and a separate time window.
const drinksAssignment: MenuCategoryResponse = {
    id: 'link-3',
    category: drinks,
    displayOrder: 3,
    servingTimeWindow: null,
};
const archivedAssignment: MenuCategoryResponse = {
    id: 'link-4',
    category: archive,
    displayOrder: 1,
    servingTimeWindow: { startTime: '00:30', endTime: '01:30' },
};

// Set the same inputs that the menu page passes when it opens the editor.
function render(
    assignments: readonly MenuCategoryResponse[] = [archivedAssignment, drinksAssignment],
) {
    const fixture = TestBed.createComponent(MenuCategoryEditor);
    const { componentInstance, componentRef } = fixture;

    componentRef.setInput('menu', menu);
    componentRef.setInput('categories', [desserts, drinks, archive, starters]);
    componentRef.setInput('assignments', assignments);

    // Record the events the parent page receives for adding, updating and removing assignments.
    const added = vi.fn();
    const updated = vi.fn();
    const removed = vi.fn();
    componentInstance.added.subscribe(added);
    componentInstance.updated.subscribe(updated);
    componentInstance.removeRequested.subscribe(removed);

    fixture.detectChanges();

    return { fixture, root: fixture.nativeElement as HTMLElement, added, updated, removed };
}

// Dispatch an input event so Signal Forms picks up the value assigned by the test.
function changeField(
    fixture: ComponentFixture<MenuCategoryEditor>,
    input: HTMLInputElement,
    value: string,
) {
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
}

// Trigger form submission and render any feedback from the editor.
function submit(fixture: ComponentFixture<MenuCategoryEditor>, form: HTMLFormElement) {
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    fixture.detectChanges();
}

describe('MenuCategoryEditor', () => {

    // Select two categories and submit them in one batch. Keep the draft after a server error
    // and clear it once the parent confirms that the assignments were saved.
    it('sends one batch and keeps drafts until the assignments are saved', () => {
        const { fixture, root, added } = render();

        // The picker shows unassigned categories with their internal names. Existing links stay visible.
        const picker = [...root.querySelectorAll<HTMLLabelElement>('.picker-option')];

        expect(picker.map((option) => option.textContent?.trim())).toEqual([
            'Empfehlungen (empfehlungen-kalt)',
            'Empfehlungen (empfehlungen-suess)',
        ]);
        expect(
            [...root.querySelectorAll('.assignment-list h4')].map((heading) => heading.textContent),
        ).toEqual(['Saisonale Gerichte (saisonal)', 'Getränke (getraenke)']);

        // Select both categories. The suggested positions follow the highest existing position.
        for (const option of picker) {
            option.querySelector('input')!.click();
            fixture.detectChanges();
        }

        const batchForm = root.querySelector<HTMLFormElement>(
            'form[aria-label="Neue Zuordnungen"]',
        )!;
        const [startTime, endTime] =
            batchForm.querySelectorAll<HTMLInputElement>('input[type="time"]');

        // Give the first row a window across midnight and leave the second on the menu's hours.
        changeField(fixture, startTime, '23:30:15');
        changeField(fixture, endTime, '01:15');
        submit(fixture, batchForm);

        expect(added).toHaveBeenCalledExactlyOnceWith([
            {
                categoryId: starters.id,
                displayOrder: 4,
                servingTimeWindow: { startTime: '23:30:15', endTime: '01:15' },
            },
            { categoryId: desserts.id, displayOrder: 5, servingTimeWindow: null },
        ]);

        // The parent reports a rejected save. The entered time must still be in the form.
        fixture.componentRef.setInput('serverError', 'Die Position wurde inzwischen vergeben.');
        fixture.detectChanges();

        expect(root.querySelector('[role="alert"]')?.textContent).toContain('inzwischen vergeben');
        expect(startTime.value).toBe('23:30:15');

        // Simulate the parent supplying the saved assignments and clearing the completed draft.
        fixture.componentRef.setInput('serverError', '');
        fixture.componentRef.setInput('assignments', [
            archivedAssignment,
            drinksAssignment,
            { id: 'link-1', category: starters, displayOrder: 4, servingTimeWindow: null },
            { id: 'link-2', category: desserts, displayOrder: 5, servingTimeWindow: null },
        ]);
        fixture.componentInstance.resetAddForm();
        fixture.detectChanges();

        expect(root.querySelector('form[aria-label="Neue Zuordnungen"]')).toBeNull();
    });

    // Block incomplete form data and emit complete input for server-side conflict checks.
    it('checks input shape and delegates conflicts to the API', () => {
        const { fixture, root, added } = render();

        root.querySelector<HTMLInputElement>('.picker-option input')!.click();
        fixture.detectChanges();

        const batchForm = root.querySelector<HTMLFormElement>(
            'form[aria-label="Neue Zuordnungen"]',
        )!;
        const [position, startTime, endTime] = batchForm.querySelectorAll('input');

        // Try submitting with a missing position and then with a fractional one.
        changeField(fixture, position, '');
        submit(fixture, batchForm);

        changeField(fixture, position, '3.5');
        submit(fixture, batchForm);

        // With a position set, an unfinished time window still blocks submission.
        changeField(fixture, position, '3');
        changeField(fixture, startTime, '22:00');
        submit(fixture, batchForm);

        expect(root.querySelector('[role="alert"]')?.textContent).toContain('Beginn und Ende');
        expect(added).not.toHaveBeenCalled();

        // Position 3 already exists and 03:00 is outside the menu window. The API decides both.
        changeField(fixture, endTime, '03:00');
        submit(fixture, batchForm);

        expect(added).toHaveBeenCalledExactlyOnceWith([
            {
                categoryId: starters.id,
                displayOrder: 3,
                servingTimeWindow: { startTime: '22:00', endTime: '03:00' },
            },
        ]);
    });

    // Edit the link to an archived category and request removal of the same saved link.
    it('edits and requests removal by assignment ID, including an archived category', () => {
        const { fixture, root, updated, removed } = render();

        // Open the assignment for the archived category.
        // Assignments are sorted by display order, so the archived assignment is the first one.
        const row = root.querySelector('.assignment-list li')!;
        row.querySelector<HTMLButtonElement>('button[aria-label$="bearbeiten"]')!.click();
        fixture.detectChanges();

        // Move the assignment and clear both times so it inherits the menu hours.
        const editForm = row.querySelector('form')!;
        const [position, startTime, endTime] = editForm.querySelectorAll('input');

        changeField(fixture, position, '2');
        changeField(fixture, startTime, '');
        changeField(fixture, endTime, '');
        submit(fixture, editForm);

        expect(updated).toHaveBeenCalledExactlyOnceWith({
            assignmentId: archivedAssignment.id,
            request: { displayOrder: 2, servingTimeWindow: null },
        });

        // Apply the saved response and close the edit form as the parent page would.
        const updatedAssignment = {
            ...archivedAssignment,
            displayOrder: 2,
            servingTimeWindow: null,
        };
        fixture.componentRef.setInput('assignments', [updatedAssignment, drinksAssignment]);
        fixture.componentInstance.resetEditForm();
        fixture.detectChanges();

        expect(row.querySelector('form')).toBeNull();

        // The removal event identifies the refreshed assignment.
        row.querySelector<HTMLButtonElement>('button[aria-label$="entfernen"]')!.click();
        expect(removed).toHaveBeenCalledExactlyOnceWith(updatedAssignment);
    });

    // The form can represent the same time without trailing seconds. Saving should close
    // the editor without an update when the values still match the saved assignment.
    it('closes an unchanged edit without emitting an update', () => {
        const { fixture, root, updated } = render([
            {
                ...archivedAssignment,
                servingTimeWindow: { startTime: '00:30:00', endTime: '01:30:00' },
            },
        ]);

        root.querySelector<HTMLButtonElement>('button[aria-label$="bearbeiten"]')!.click();
        fixture.detectChanges();

        const editForm = root.querySelector<HTMLFormElement>(
            'form[aria-label="Zuordnung bearbeiten"]',
        )!;
        const [startTime, endTime] =
            editForm.querySelectorAll<HTMLInputElement>('input[type="time"]');

        // Submit the same window using the shorter time format.
        changeField(fixture, startTime, '00:30');
        changeField(fixture, endTime, '01:30');
        submit(fixture, editForm);

        expect(updated).not.toHaveBeenCalled();
        expect(root.querySelector('.assignment-edit')).toBeNull();
    });
});
