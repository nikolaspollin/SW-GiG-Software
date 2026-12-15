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
    };

    const archived: CategoryResponse = {
        id: 'old-drinks',
        displayName: 'Alte Getränkekarte',
        internalName: 'old-drinks',
        lifecycleStatus: 'ARCHIVED',
    };

    function editor(initial: ProductResponse | null = null) {
        const fixture = TestBed.createComponent(ProductEditor);
        fixture.componentRef.setInput('initial', initial);
        fixture.componentRef.setInput('categories', [drinks, archived]);
        fixture.detectChanges();

        const component = fixture.componentInstance;
        const saved = vi.fn();
        component.saved.subscribe(saved);
        return { fixture, component, saved, element: fixture.nativeElement as HTMLElement };
    }

    // The form sends one category ID, a numeric price and boolean availability.
    it('saves the selected category and availability', () => {
        const { component, element, saved } = editor();
        // Directly set name value without using ui fields
        component.values.update((values) => ({ ...values, name: ' Cappuccino ' }));

        const category = element.querySelector<HTMLSelectElement>('#product-category')!;
        category.value = drinks.id;
        category.dispatchEvent(new Event('input'));

        const price = element.querySelector<HTMLInputElement>('#product-price')!;
        price.value = '3.25';
        price.dispatchEvent(new Event('input'));

        const availability = element.querySelector<HTMLSelectElement>('#product-availability')!;
        expect(availability.value).toBe('true');
        availability.value = 'false';
        availability.dispatchEvent(new Event('input'));

        component.submit(new Event('submit'));

        expect(saved).toHaveBeenCalledWith({
            name: 'Cappuccino',
            description: null,
            price: 3.25,
            lifecycleStatus: 'DRAFT',
            available: false,
            categoryId: drinks.id,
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
        } satisfies ProductResponse);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(category.value).toBe(archived.id);
        component.submit(new Event('submit'));
        expect(saved).toHaveBeenCalledWith(expect.objectContaining({ categoryId: archived.id }));
    });
});
