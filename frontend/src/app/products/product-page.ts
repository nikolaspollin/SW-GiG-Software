import { Component, computed, ElementRef, inject, signal, viewChild } from '@angular/core';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { of, switchMap } from 'rxjs';
import { AllergenApi } from '../allergens/api/allergen-api';
import type { Allergen } from '../allergens/api/allergen-models';
import { AuthService } from '../auth/auth-service';
import { CategoryApi } from '../categories/api/category-api';
import type { CategoryResponse } from '../categories/api/category-models';
import { AllergenPills } from '../shared/allergens/allergen-pills';
import { ExtraList } from '../shared/extras/extra-list/extra-list';
import { STATUS_LABELS } from '../shared/lifecycle-status';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import { ManagementPage } from '../shared/management/management-page';
import { ProductApi, productErrorMessage } from './api/product-api';
import type {
    ProductFilters,
    ProductPageResponse,
    ProductRequest,
    ProductResponse,
} from './api/product-models';
import { ProductEditor } from './editor/product-editor';

const euro = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' });
const EMPTY_FILTERS: ProductFilters = { name: '', lifecycleStatus: '', available: '' };

@Component({
    selector: 'app-product-page',
    imports: [FormField, ProductEditor, DeleteDialog, AllergenPills, ExtraList],
    templateUrl: './product-page.html',
    styleUrls: ['../shared/styles/management-page.css', './product-page.css'],
})
export class ProductPage extends ManagementPage<ProductResponse, ProductRequest> {
    protected override readonly api = inject(ProductApi);
    protected override readonly errorMessage = productErrorMessage;
    private readonly auth = inject(AuthService);
    private readonly categoryApi = inject(CategoryApi);
    private readonly allergenApi = inject(AllergenApi);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    // Stores the current form values. Paging uses the filters from the last successful search (appliedFilters).
    private readonly filters = signal(EMPTY_FILTERS);
    private appliedFilters = EMPTY_FILTERS;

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
    protected readonly allergens = signal<Allergen[] | null>(null);
    protected readonly allergenLoadError = signal('');
    protected readonly canManageProducts = computed(() => this.auth.hasAnyRole(['MANAGER']));
    protected readonly hasAssignableCategory = computed(
        () =>
            this.categories()?.some((category) => category.lifecycleStatus !== 'ARCHIVED') ?? false,
    );
    protected readonly pagination = signal<ProductPageResponse['page'] | null>(null);
    protected readonly filterForm = form(this.filters, (path) => maxLength(path.name, 255));
    protected readonly statusLabels = STATUS_LABELS;
    protected readonly formatPrice = euro.format;

    override reload() {
        return this.runWithBusyState(
            async () => {
                await this.fetchPage();
                if (this.destroyRef.destroyed) return;

                this.loading.set(false);

                // Product DTOs include the assigned allergens shown on the cards for all staff.
                // Only the manager editor needs the full allergen list.
                if (!this.canManageProducts()) return;

                // The list stays readable when an editor's choices cannot be loaded.
                this.allergens.set(null);
                await Promise.all([
                    this.executeRequest(
                        this.categoryApi.list(),
                        (categories) => this.categories.set(categories),
                        'Die Kategorien konnten nicht geladen werden. Versuche es mit „Aktualisieren“ erneut.',
                        this.categoryLoadError,
                    ),
                    this.executeRequest(
                        this.allergenApi.list(),
                        (allergens) => this.allergens.set(allergens),
                        'Die Allergene konnten nicht geladen werden. Versuche es mit „Aktualisieren“ erneut.',
                        this.allergenLoadError,
                    ),
                ]);
            },
            true,
        );
    }

    protected search(event: Event) {
        event.preventDefault();

        if (this.filterForm().valid())
            void this.loadPage(0, this.filters());
    }

    protected loadPage(page: number, filters?: ProductFilters) {
        return this.runWithBusyState(() => this.fetchPage(page, filters), true);
    }

    protected changeAvailability(product: ProductResponse, event: Event) {
        if (product.lifecycleStatus !== 'ACTIVE' || this.editor()) return;

        const available = !product.available;
        const trigger = event.currentTarget as HTMLElement;

        return this.runWithBusyState(async () => {
            await this.executeRequest(
                this.api.changeAvailability(product.id, available),
                async () => {
                    this.replace({ ...product, available });

                    // The updated product may no longer match the current availability filter.
                    await this.fetchPage();
                    if (this.destroyRef.destroyed) return;

                    this.message.set(
                        available
                            ? `„${product.name}“ ist wieder verfügbar.`
                            : `„${product.name}“ wurde als ausverkauft markiert.`,
                    );
                },
                'Die Verfügbarkeit konnte nicht geändert werden.',
            );

            if (!this.destroyRef.destroyed) this.focusAfterRender(trigger);
        });
    }

    protected override canEdit(product: ProductResponse): boolean {
        return this.canManageProducts() && product.lifecycleStatus !== 'ARCHIVED';
    }

    protected override replace(product: ProductResponse): void {
        // Opening an editor can refresh a visible item, but the backend owns the list order.
        // Map keeps the backend item order.
        this.items.update(
            (items) => items?.map((item) => (item.id === product.id ? product : item)) ?? null,
        );
    }

    protected override applySave() {
        return this.fetchPage();
    }

    protected override applyDeletion() {
        return this.fetchPage();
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

    private fetchPage(page = this.pagination()?.number ?? 0, filters = this.appliedFilters) {
        const effectiveFilters: ProductFilters = this.canManageProducts()
            ? filters
            : { ...filters, lifecycleStatus: 'ACTIVE' };

        // Build request chain
        // Fetch desired page and load it into a pipeline
        const request = this.api.list(effectiveFilters, page).pipe(
            // switchMap is used to concatenate the inner api request with the outer one.
            switchMap((result) => {
                // Archiving or editing a product can decrease the page result count, which means the currently selected page might be no longer available.
                if (page > 0 && page >= result.page.totalPages)
                    return this.api.list(effectiveFilters, 0);

                return of(result);
            }),
        );

        // Actual api call
        return this.executeRequest(
            request,
            (result) => {
                // Pagination follows the last successful search while the form can be edited.
                this.appliedFilters = effectiveFilters;
                this.pagination.set(result.page);
                this.items.set(result.content);
            },
            this.loadError,
        );
    }
}
