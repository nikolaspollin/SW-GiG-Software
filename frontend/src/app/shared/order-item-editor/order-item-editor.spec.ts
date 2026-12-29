import { TestBed } from '@angular/core/testing';
import { OrderItemEditor } from './order-item-editor';
import type { Product } from './order-item-models';

describe('OrderItemEditor', () => {
    const pasta: Product = {
        id: 'pasta',
        name: 'Pasta',
        price: 12.5,
        active: true,
        available: true,
        extras: { cheese: { id: 'cheese', name: 'Cheese', surcharge: 1.5, maximumQuantity: 2 } },
        allergens: [],
    };

    function createEditor() {
        const fixture = TestBed.createComponent(OrderItemEditor);
        fixture.componentRef.setInput('product', pasta);
        fixture.detectChanges();
        return fixture;
    }

    it('emits the selection without any prices', () => {
        const fixture = createEditor();
        const editor = fixture.componentInstance;
        const saved = vi.fn();
        editor.saved.subscribe(saved);

        editor.values.set({ quantity: 2, note: 'No salt' });
        editor.extraQuantities.set({ cheese: 2 });
        editor.submit(new Event('submit'));

        expect(saved).toHaveBeenCalledWith({
            productId: 'pasta',
            quantity: 2,
            note: 'No salt',
            extras: [{ extraId: 'cheese', quantity: 2 }],
        });
    });

    it('does not emit invalid quantities, long notes or while busy', () => {
        const fixture = createEditor();
        const editor = fixture.componentInstance;
        const saved = vi.fn();
        editor.saved.subscribe(saved);

        for (const quantity of [0, 100, 1.5]) {
            editor.values.set({ quantity, note: '' });
            editor.submit(new Event('submit'));
        }

        editor.values.set({ quantity: 1, note: 'x'.repeat(501) });
        editor.submit(new Event('submit'));

        editor.values.set({ quantity: 1, note: '' });
        editor.extraQuantities.set({ cheese: 3 });
        editor.submit(new Event('submit'));

        editor.extraQuantities.set({});
        fixture.componentRef.setInput('busy', true);
        editor.submit(new Event('submit'));

        expect(saved).not.toHaveBeenCalled();
    });

    it('resets its inputs when another product is opened', () => {
        const fixture = createEditor();
        const editor = fixture.componentInstance;
        editor.values.set({ quantity: 3, note: 'Pasta note' });
        editor.extraQuantities.set({ cheese: 2 });

        fixture.componentRef.setInput('product', { ...pasta, id: 'water', extras: {} });
        fixture.detectChanges();

        expect(editor.values()).toEqual({ quantity: 1, note: '' });
        expect(editor.extraQuantities()).toEqual({});
    });
});
