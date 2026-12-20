import {
    afterNextRender,
    Component,
    computed,
    ElementRef,
    input,
    linkedSignal,
    output,
    viewChild,
} from '@angular/core';
import { form, FormField, max, maxLength, min, required, validate } from '@angular/forms/signals';
import { CartItem, ItemInput, Product } from './cart-api';
import { GUEST_EDITOR_TEXTS } from './item-editor-texts';

// Without an initial item the editor adds a new item, otherwise it edits the given one.
@Component({
    selector: 'app-item-editor',
    imports: [FormField],
    templateUrl: './item-editor.html',
    styleUrl: './item-editor.css',
})
export class ItemEditor {
    readonly product = input.required<Product>();
    readonly initial = input<CartItem | null>(null);
    readonly busy = input(false);
    // Guests and service staff use the same editor in different languages.
    readonly texts = input(GUEST_EDITOR_TEXTS);
    readonly saved = output<ItemInput>();
    readonly cancelled = output<void>();

    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    readonly values = linkedSignal({
        source: () => ({ product: this.product().id, item: this.initial() }),
        computation: ({ item }) => ({ quantity: item?.quantity ?? 1, note: item?.note ?? '' }),
    });

    readonly fields = form(this.values, (path) => {
        required(path.quantity);
        min(path.quantity, 1);
        max(path.quantity, 99);
        validate(path.quantity, ({ value }) =>
            Number.isInteger(value()) ? null : { kind: 'integer' },
        );
        maxLength(path.note, 500);
    });

    readonly extras = computed(() => Object.values(this.product().extras));

    readonly extraQuantities = linkedSignal({
        source: () => ({ product: this.product().id, item: this.initial() }),
        computation: ({ item }): Record<string, number> =>
            Object.fromEntries(
                (item?.extras ?? []).map((extra) => [extra.extraId, extra.quantity]),
            ),
    });

    readonly extrasValid = computed(() =>
        this.extras().every((extra) => {
            const count = this.extraQuantities()[extra.id] ?? 0;
            return Number.isInteger(count) && count >= 0 && count <= extra.maximumQuantity;
        }),
    );

    readonly canSave = computed(() => {
        if (this.busy() || !this.product().available) return false;
        return this.fields().valid() && this.extrasValid();
    });

    constructor() {
        afterNextRender(() => this.heading().nativeElement.focus());
    }

    setExtra(extraId: string, event: Event) {
        const count = (event.target as HTMLInputElement).valueAsNumber;
        this.extraQuantities.update((quantities) => ({ ...quantities, [extraId]: count }));
    }

    submit(event: Event) {
        event.preventDefault();
        if (!this.canSave()) return;

        const { quantity, note } = this.values();
        const quantities = this.extraQuantities();
        this.saved.emit({
            productId: this.product().id,
            quantity,
            note,
            extras: this.extras()
                .filter((extra) => (quantities[extra.id] ?? 0) > 0)
                .map((extra) => ({ extraId: extra.id, quantity: quantities[extra.id] })),
        });
    }
}
