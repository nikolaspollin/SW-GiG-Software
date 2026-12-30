import { TestBed } from '@angular/core/testing';
import { CategoryRequest, CategoryResponse } from '../api/category-models';
import { CategoryEditor } from './category-editor';
import { Extra } from '../../shared/extras/extra-models';

// Exercise form logic and emitted payloads without a page or HTTP backend
describe('CategoryEditor', () => {
    const category: CategoryResponse = {
        id: 'category-1',
        displayName: 'Getränke',
        internalName: 'drinks',
        lifecycleStatus: 'ACTIVE',
        extras: [],
    };

    // Initialize through the Angular input and observe save events without replacing the output.
    function editor(initial: CategoryResponse | null = category) {
        const fixture = TestBed.createComponent(CategoryEditor);

        fixture.componentRef.setInput('initial', initial);
        fixture.detectChanges();
        const saved = vi.fn();
        // Spy on saved category
        fixture.componentInstance.saved.subscribe(saved);

        return { fixture, component: fixture.componentInstance, saved };
    }

    function setValue(input: HTMLInputElement, value: string) {
        input.value = value;
        input.dispatchEvent(new Event('input'));
    }

    // The payload contains only editable API fields, with surrounding whitespace removed.
    it('emits category data with trimmed names and no response ID', () => {
        const { component, saved } = editor();

        component.values.set({
            displayName: ' Kalte Getränke ',
            internalName: ' cold-drinks ',
            lifecycleStatus: 'DRAFT',
            extras: [],
        });

        component.submit(new Event('submit'));

        expect(saved).toHaveBeenCalledWith({
            displayName: 'Kalte Getränke',
            internalName: 'cold-drinks',
            lifecycleStatus: 'DRAFT',
            extras: [],
        });
    });

    // Both names are required and limited to the backend's 255-character column size.
    it('blocks blank and oversized names', () => {
        const { component, saved } = editor(null);

        const valid: CategoryRequest = {
            displayName: 'Getränke',
            internalName: 'drinks',
            lifecycleStatus: 'DRAFT',
            extras: [],
        };
        const invalidValues: Partial<CategoryRequest>[] = [
            { displayName: '' },
            { displayName: '   ' },
            { internalName: '   ' },
            { displayName: 'x'.repeat(256) },
            { internalName: 'x'.repeat(256) },
        ];

        // Reset to valid baseline data before checking each independent validation failure.
        for (const invalid of invalidValues) {
            component.values.set({ ...valid, ...invalid });
            component.submit(new Event('submit'));
        }

        expect(saved).not.toHaveBeenCalled();
    });

    // Keep an edited ID, omit removed extras and submit new ones without an ID.
    it('saves the edited extra list with the category', () => {
        const lemon: Extra = { id: 'lemon', name: 'Zitrone', surcharge: 0.5, maximumQuantity: 2 };
        const ice: Extra = { id: 'ice', name: 'Eiswürfel', surcharge: 0, maximumQuantity: 1 };

        const { fixture, component, saved } = editor({ ...category, extras: [lemon, ice] });
        const element = fixture.nativeElement as HTMLElement;
        const collectExtraRows = () => element.querySelectorAll('.extra-row');

        // Rename Zitrone, remove Eiswürfel and add a blank row for Minze.
        setValue(collectExtraRows()[0].querySelector('input')!, ' Zitronenscheibe ');
        collectExtraRows()[1].querySelector('button')!.click();
        element.querySelector<HTMLButtonElement>('app-extra-fields > fieldset > button')!.click();
        fixture.detectChanges();

        // A newly added row must be completed before the parent form can be saved.
        component.submit(new Event('submit'));
        expect(saved).not.toHaveBeenCalled();

        const [name, surcharge, quantity] = collectExtraRows()[1].querySelectorAll('input');
        setValue(name, 'Minze');
        setValue(surcharge, '0.25');
        setValue(quantity, '3');
        component.submit(new Event('submit'));

        expect(saved).toHaveBeenCalledWith(
            expect.objectContaining({
                extras: [
                    { ...lemon, name: 'Zitronenscheibe' },
                    { id: null, name: 'Minze', surcharge: 0.25, maximumQuantity: 3 },
                ],
            }),
        );
    });

    // Keep the initial category active so the form validator handles the invalid status.
    it.each(['ARCHIVED', 'UNKNOWN'])('rejects %s as a form status', (status) => {
        const { component, saved } = editor();

        component.values.update((values) => ({
            ...values,
            lifecycleStatus: status as CategoryRequest['lifecycleStatus'],
        }));

        expect(component.fields.lifecycleStatus().invalid()).toBe(true);

        component.submit(new Event('submit'));
        expect(saved).not.toHaveBeenCalled();
    });

    // Selecting another category must replace local edits and reset attempted validation.
    it('resets local edits when the initial category changes', () => {
        const { fixture, component, saved } = editor();

        // Mock local change
        component.values.update((values) => ({ ...values, displayName: 'Ungespeichert' }));
        component.attempted.set(true);

        fixture.componentRef.setInput('initial', {
            ...category,
            id: 'category-2',
            displayName: 'Desserts',
            internalName: 'desserts',
        });
        fixture.detectChanges();

        expect(component.values().displayName).toBe('Desserts');
        expect(component.values().internalName).toBe('desserts');
        expect(component.attempted()).toBe(false);
        expect(saved).not.toHaveBeenCalled();
    });

    // Prevent repeated submissions while busy and reject attempts to edit archived categories.
    it('does not emit saves while busy or archived', () => {
        const { fixture, component, saved } = editor();

        fixture.componentRef.setInput('busy', true);
        component.submit(new Event('submit'));

        fixture.componentRef.setInput('busy', false);
        fixture.componentRef.setInput('initial', { ...category, lifecycleStatus: 'ARCHIVED' });
        component.submit(new Event('submit'));

        expect(saved).not.toHaveBeenCalled();
    });
});
