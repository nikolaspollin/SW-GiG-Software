import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import type { CrudApi } from '../../shared/management/crud-api';
import type {
    ProductFilters,
    ProductPageResponse,
    ProductRequest,
    ProductResponse,
} from './product-models';

@Service()
export class ProductApi implements CrudApi<ProductResponse, ProductRequest> {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/products';

    list(filters: ProductFilters, page: number) {
        let params = new HttpParams().set('page', page);
        const name = filters.name.trim();

        if (name)
            params = params.set('name', name);
        if (filters.lifecycleStatus)
            params = params.set('lifecycleStatus', filters.lifecycleStatus);
        if (filters.available)
            params = params.set('available', filters.available);

        return this.http.get<ProductPageResponse>(this.root, { params });
    }

    get(id: string) {
        return this.http.get<ProductResponse>(`${this.root}/${encodeURIComponent(id)}`);
    }

    create(product: ProductRequest) {
        return this.http.post<ProductResponse>(this.root, product);
    }

    update(id: string, product: ProductRequest) {
        return this.http.put<ProductResponse>(`${this.root}/${encodeURIComponent(id)}`, product);
    }

    changeAvailability(id: string, available: boolean) {
        return this.http.put<void>(`${this.root}/${encodeURIComponent(id)}/availability`, {
            available,
        });
    }

    delete(id: string) {
        return this.http.delete<void>(`${this.root}/${encodeURIComponent(id)}`);
    }
}

export function productErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;

    if (error.status === 0) {
        return 'Der Server ist nicht erreichbar. Prüfe die Verbindung und versuche es erneut.';
    }
    if (error.status === 400) {
        return 'Bitte prüfe die Produktdaten, insbesondere Preis, Kategorie und Extras.';
    }

    const body: unknown = error.error;
    const detail = body && typeof body === 'object' && 'detail' in body ? body.detail : null;

    switch (detail) {
        case 'Extra IDs must be unique and belong to the product or category being edited':
            return 'Die Extras passen nicht zum Produkt. Aktualisiere die Übersicht und prüfe deine Eingaben.';
        case 'Category not found':
        case 'Archived categories cannot be assigned to a product':
            return 'Die gewählte Kategorie ist nicht verfügbar. Aktualisiere die Übersicht und wähle eine verfügbare Kategorie.';
        case 'Allergen not found':
            return 'Ein ausgewähltes Allergen ist nicht verfügbar. Aktualisiere die Übersicht und prüfe deine Auswahl.';
        case 'Product not found':
            return 'Das Produkt wurde nicht gefunden. Bitte aktualisiere die Übersicht.';
        case 'Product cannot be created or updated in archived state':
            return 'Archivierte Produkte können nicht mehr bearbeitet oder aktiviert werden.';
        case 'Availability can only be changed for active products':
            return 'Die Verfügbarkeit kann nur für aktive Produkte geändert werden.';
        case 'Product was changed by another request':
            return 'Das Produkt wurde inzwischen geändert. Bitte aktualisiere die Übersicht.';
        default:
            return fallback;
    }
}
