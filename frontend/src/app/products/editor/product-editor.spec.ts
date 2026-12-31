import { TestBed } from '@angular/core/testing';
import type { CategoryResponse } from '../../categories/api/category-models';
import type { ProductResponse } from '../api/product-models';
import { ProductEditor } from './product-editor';

describe('ProductEditor', () => {
    const drinks: CategoryResponse = {
        id: 'drinks',
        displayName: 'Getränke',
        internalName: 'drinks',
        lifecycleStatus: 'ACTIVE',
        extras: [{ id: 'lemon', name: 'Zitrone', surcharge: 0.5, maximumQuantity: 1 }],
    };

    const archived: CategoryResponse = {
        id: 'old-drinks',
        displayName: 'Alte Getränkekarte',
        internalName: 'old-drinks',
        lifecycleStatus: 'ARCHIVED',
        extras: [],
    };

    const milk = { id: 'milk', name: 'Milch' };

    function editor(initial: ProductResponse | null = null) {
        const fixture = TestBed.createComponent(ProductEditor);
        fixture.componentRef.setInput('initial', initial);
        fixture.componentRef.setInput('categories', [drinks, archived]);
        fixture.componentRef.setInput('allergens', [milk]);
        fixture.detectChanges();

        const component = fixture.componentInstance;
        const saved = vi.fn();
        component.saved.subscribe(saved);
        return { fixture, component, saved, element: fixture.nativeElement as HTMLElement };
    }

    // The form sends IDs for the category and selected allergens.
    it('saves the selected category, availability and allergen', () => {
        const { fixture, component, element, saved } = editor();
        // Directly set name value without using ui fields
        component.values.update((values) => ({ ...values, name: ' Cappuccino ' }));

        const category = element.querySelector<HTMLSelectElement>('#product-category')!;
        category.value = drinks.id;
        category.dispatchEvent(new Event('input'));
        fixture.detectChanges();

        // The category's extra is visible as a hint and stays outside the editable product list.
        expect(element.textContent).toContain('Zitrone');
        expect(element.querySelector('app-extra-fields input')).toBeNull();

        const price = element.querySelector<HTMLInputElement>('#product-price')!;
        price.value = '3.25';
        price.dispatchEvent(new Event('input'));

        const availability = element.querySelector<HTMLSelectElement>('#product-availability')!;
        expect(availability.value).toBe('true');
        availability.value = 'false';
        availability.dispatchEvent(new Event('input'));

        element.querySelector<HTMLInputElement>('.allergen-option input')!.click();

        component.submit(new Event('submit'));

        expect(saved).toHaveBeenCalledWith({
            name: 'Cappuccino',
            description: null,
            price: 3.25,
            lifecycleStatus: 'DRAFT',
            available: false,
            categoryId: drinks.id,
            allergenIds: [milk.id],
            extras: [],
        });
    });

    // Missing or unknown categories and invalid prices prevent saving.
    it('blocks invalid categories and prices', () => {
        const { component, saved } = editor();
        const valid = {
            ...component.values(),
            name: 'Cappuccino',
            categoryId: drinks.id,
            price: 3.25,
        };

        for (const categoryId of ['', 'unknown-category']) {
            component.values.set({ ...valid, categoryId });
            component.submit(new Event('submit'));
        }

        for (const price of [null, -0.01, 3.251, 10_000_000_000]) {
            component.values.set({ ...valid, price });
            component.submit(new Event('submit'));
        }

        expect(saved).not.toHaveBeenCalled();
    });

    // An archived category can be retained when it is already assigned, but not newly chosen.
    it('retains the existing archived category when editing', async () => {
        const { fixture, component, element, saved } = editor();
        const category = element.querySelector<HTMLSelectElement>('#product-category')!;

        // Check that editor filtered archived category
        expect(Array.from(category.options, (option) => option.value)).toEqual(['', drinks.id]);

        fixture.componentRef.setInput('initial', {
            id: 'coffee',
            name: 'Kaffee',
            description: null,
            price: 2.5,
            lifecycleStatus: 'ACTIVE',
            available: false,
            category: archived,
            allergens: [milk],
            extras: [],
        } satisfies ProductResponse);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(category.value).toBe(archived.id);
        const allergen = element.querySelector<HTMLInputElement>('.allergen-option input')!;
        expect(allergen.checked).toBe(true);

        // An explicit empty selection removes the last assignment.
        allergen.click();
        component.submit(new Event('submit'));
        expect(saved).toHaveBeenCalledWith(
            expect.objectContaining({ categoryId: archived.id, allergenIds: [] }),
        );
    });
});
