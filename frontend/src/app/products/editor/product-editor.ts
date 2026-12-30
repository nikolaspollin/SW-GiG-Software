import {
    afterRenderEffect,
    Component,
    computed,
    ElementRef,
    input,
    linkedSignal,
    output,
    viewChild,
} from '@angular/core';
import {
    applyEach,
    form,
    FormField,
    max,
    maxLength,
    min,
    required,
    validate,
} from '@angular/forms/signals';
import type { Allergen } from '../../allergens/api/allergen-models';
import type { CategoryResponse } from '../../categories/api/category-models';
import { ExtraFields } from '../../shared/extras/extra-fields';
import { extraSchema, toExtraRequests } from '../../shared/extras/extra-form';
import type { ExtraFormValues } from '../../shared/extras/extra-models';
import type { ProductRequest, ProductResponse } from '../api/product-models';

interface ProductEditorValues extends Omit<
    ProductRequest,
    'description' | 'price' | 'available' | 'allergenIds' | 'extras'
> {
    description: string;
    price: number | null;
    available: 'true' | 'false';
    allergenIds: string[];
    extras: ExtraFormValues[];
}

@Component({
    selector: 'app-product-editor',
    imports: [ExtraFields, FormField],
    templateUrl: './product-editor.html',
    styleUrls: ['../../shared/styles/management-editor.css', './product-editor.css'],
})
export class ProductEditor {
    readonly initial = input<ProductResponse | null>(null);
    readonly categories = input<readonly CategoryResponse[]>([]);
    readonly allergens = input<readonly Allergen[] | null>(null);
    readonly busy = input(false);
    readonly serverError = input('');
    readonly saved = output<ProductRequest>();
    readonly cancelled = output<void>();
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    protected readonly formatPrice = new Intl.NumberFormat('de-DE', {
        style: 'currency',
        currency: 'EUR',
    }).format;

    readonly attempted = linkedSignal({ source: this.initial, computation: () => false });

    // Parent page loads all categories into editor, editor needs to filter out archived categories
    readonly categoryOptions = computed(() => {
        const current = this.initial()?.category;
        const options = this.categories().filter(
            (category) => category.lifecycleStatus !== 'ARCHIVED' || category.id === current?.id,
        );

        // Keep the existing assignment available even if it is absent from the category list.
        if (current && !options.some((category) => category.id === current.id))
            options.push(current);

        return options.sort(
            (a, b) =>
                a.displayName.localeCompare(b.displayName, 'de') ||
                a.internalName.localeCompare(b.internalName, 'de'),
        );
    });

    readonly allergenOptions = computed(() => {
        const catalog = this.allergens();
        if (catalog === null) return null;

        // The freshly loaded product can contain a newer assignment than the catalog.
        const existing = this.initial()?.allergens ?? [];
        return [
            ...catalog,
            ...existing.filter((allergen) => !catalog.some(({ id }) => id === allergen.id)),
        ];
    });

    readonly values = linkedSignal<ProductEditorValues>(() => {
        const product = this.initial();

        return {
            name: product?.name ?? '',
            description: product?.description ?? '',
            price: product?.price ?? null,
            lifecycleStatus: product?.lifecycleStatus === 'ACTIVE' ? 'ACTIVE' : 'DRAFT',
            available: product?.available === false ? 'false' : 'true',
            categoryId: product?.category.id ?? '',
            allergenIds: product?.allergens.map(({ id }) => id) ?? [],
            // Form needs to work with extra array copy
            extras: product?.extras.map((extra) => ({ ...extra })) ?? [],
        };
    });

    protected readonly inheritedExtras = computed(() => {
        // The freshly loaded product includes the latest extras for its current category.
        const categoryId = this.values().categoryId;
        const current = this.initial()?.category;
        const category =
            current?.id === categoryId
                ? current
                : this.categoryOptions().find(({ id }) => id === categoryId);
        return category?.extras ?? [];
    });

    readonly fields = form(this.values, (path) => {
        required(path.name);
        maxLength(path.name, 255);
        validate(path.name, ({ value }) => (value().trim() ? null : { kind: 'blank' }));

        maxLength(path.description, 1000);

        required(path.price);
        min(path.price, 0);
        max(path.price, 9_999_999_999.99);
        // Validate decimal precision without multiplying a floating-point amount.
        validate(path.price, ({ value }) =>
            value() === null || /^\d+(?:\.\d{1,2})?$/.test(String(value()))
                ? null
                : { kind: 'price' },
        );

        required(path.categoryId);
        validate(path.categoryId, ({ value }) =>
            this.categoryOptions().some((category) => category.id === value())
                ? null
                : { kind: 'category' },
        );

        applyEach(path.extras, extraSchema);
    });

    constructor() {
        afterRenderEffect(() => {
            this.initial();
            this.focusHeading();
        });
    }

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    setAllergen(id: string, checked: boolean) {
        this.values.update((values) => ({
            ...values,
            allergenIds: checked
                ? [...values.allergenIds, id]
                : values.allergenIds.filter((current) => current !== id),
        }));
    }

    submit(event: Event) {
        event.preventDefault();
        this.attempted.set(true);

        const {
            name, description, price, lifecycleStatus, available,
            categoryId, allergenIds, extras,
        } = this.values();
        if (
            this.busy() ||
            this.initial()?.lifecycleStatus === 'ARCHIVED' ||
            this.fields().invalid() ||
            price === null
        ) {
            return;
        }

        this.saved.emit({
            name: name.trim(),
            description: description.trim() || null,
            price,
            lifecycleStatus,
            available: available === 'true',
            categoryId,
            extras: toExtraRequests(extras),
            // A failed catalog load leaves the current assignments on the server intact.
            ...(this.allergens() === null ? {} : { allergenIds }),
        });
    }
}
