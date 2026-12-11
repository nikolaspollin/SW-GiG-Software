import { Component, computed, ElementRef, inject, signal, viewChild } from '@angular/core';
import { CategoryApi } from '../categories/api/category-api';
import type { CategoryResponse } from '../categories/api/category-models';
import { STATUS_LABELS } from '../shared/lifecycle-status';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import { ManagementPage } from '../shared/management/management-page';
import { ProductApi, productErrorMessage } from './api/product-api';
import type { ProductRequest, ProductResponse } from './api/product-models';
import { ProductEditor } from './editor/product-editor';

const euro = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' });

@Component({
    selector: 'app-product-page',
    imports: [ProductEditor, DeleteDialog],
    templateUrl: './product-page.html',
    styleUrls: ['../shared/styles/management-page.css', './product-page.css'],
})

export class ProductPage extends ManagementPage<ProductResponse, ProductRequest> {
    protected override readonly api = inject(ProductApi);
    protected override readonly errorMessage = productErrorMessage;
    private readonly categoryApi = inject(CategoryApi);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    protected override readonly loadError = 'Die Produkte konnten nicht geladen werden.';
    protected override readonly editLoadError =
        'Das Produkt konnte nicht zum Bearbeiten geladen werden.';
    protected override readonly editBlockedError =
        'Dieses Produkt wurde inzwischen archiviert und kann nicht mehr bearbeitet werden.';
    protected override readonly saveFailedError =
        'Das Produkt konnte nicht gespeichert werden. Deine Eingaben bleiben erhalten.';
    protected override readonly deleteFailedError = 'Das Produkt konnte nicht gelöscht werden.';

    protected readonly categories = signal<CategoryResponse[] | null>(null);
    protected readonly categoryLoadError = signal('');
    protected readonly hasAssignableCategory = computed(
        () =>
            this.categories()?.some((category) => category.lifecycleStatus !== 'ARCHIVED') ?? false,
    );
    protected readonly productList = computed(() =>
        [...(this.items() ?? [])].sort((a, b) => a.name.localeCompare(b.name, 'de')),
    );
    protected readonly statusLabels = STATUS_LABELS;
    protected readonly formatPrice = euro.format;

    override async reload() {
        if (this.busy()) return;

        await super.reload();
        if (this.destroyRef.destroyed) return;

        // The list stays readable even when the editor's category choices cannot be loaded.
        // Categories are necessary for product creation and editing.
        await this.run(
            this.categoryApi.list(),
            (categories) => this.categories.set(categories),
            'Die Kategorien konnten nicht geladen werden. Versuche es mit „Aktualisieren“ erneut.',
            this.categoryLoadError,
        );
    }

    protected override canEdit(product: ProductResponse): boolean {
        return product.lifecycleStatus !== 'ARCHIVED';
    }

    protected override applyDeletion(product: ProductResponse): void {
        this.replace({ ...product, lifecycleStatus: 'ARCHIVED' });
    }

    protected override saveSuccessMessage(product: ProductResponse): string {
        return `Das Produkt „${product.name}“ wurde gespeichert.`;
    }

    protected override deleteSuccessMessage(product: ProductResponse): string {
        return `Das Produkt „${product.name}“ wurde archiviert.`;
    }

    protected override focusHeading(): void {
        this.heading().nativeElement.focus();
    }
}
