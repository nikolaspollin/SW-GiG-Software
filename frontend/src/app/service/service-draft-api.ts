import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import type { Cart } from '../cart/cart-api';
import type { ItemInput, Product } from '../shared/order-item-editor/order-item-models';

export interface TableSummary {
    sessionId: string;
    tableName: string;
    servings: number;
    updatedAt: string | null;
}

export interface TableDraft {
    sessionId: string;
    tableName: string;
    draft: Cart;
}

export interface Page<T> {
    content: T[];
    page: { number: number; size: number; totalElements: number; totalPages: number };
}

export type TableSort = 'tableName,asc' | 'tableName,desc' | 'updatedAt,desc' | 'updatedAt,asc';

export interface TableFilters {
    tableName: string;
    // Day of the last change as yyyy-MM-dd in the browser's time zone, empty for all days
    date: string;
    withDraft: boolean;
    sort: TableSort;
}

@Service()
export class ServiceDraftApi {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/service';

    listTables(filters: TableFilters, page: number) {
        let params = new HttpParams().set('page', page).set('sort', filters.sort);
        const tableName = filters.tableName.trim();
        if (tableName) params = params.set('tableName', tableName);
        if (filters.withDraft) params = params.set('withDraft', true);
        return this.http.get<Page<TableSummary>>(`${this.root}/tables`, {
            params: onDay(params, filters.date),
        });
    }

    getDraft(sessionId: string) {
        return this.http.get<TableDraft>(this.draftUrl(sessionId));
    }

    addItem(sessionId: string, item: ItemInput) {
        return this.http.post<TableDraft>(`${this.draftUrl(sessionId)}/items`, item);
    }

    updateItem(sessionId: string, itemId: string, item: ItemInput) {
        return this.http.put<TableDraft>(this.itemUrl(sessionId, itemId), item);
    }

    removeItem(sessionId: string, itemId: string) {
        return this.http.delete<TableDraft>(this.itemUrl(sessionId, itemId));
    }

    searchProducts(name: string, page: number) {
        const params = new HttpParams().set('name', name.trim()).set('page', page);
        return this.http.get<Page<Product>>(`${this.root}/products`, { params });
    }

    getProduct(productId: string) {
        return this.http.get<Product>(`${this.root}/products/${encodeURIComponent(productId)}`);
    }

    private draftUrl(sessionId: string) {
        return `${this.root}/tables/${encodeURIComponent(sessionId)}/draft`;
    }

    private itemUrl(sessionId: string, itemId: string) {
        return `${this.draftUrl(sessionId)}/items/${encodeURIComponent(itemId)}`;
    }
}

// Limits a search to one day (yyyy-MM-dd) in the browser's time zone
export function onDay(params: HttpParams, date: string): HttpParams {
    if (!date) return params;
    const [year, month, day] = date.split('-').map(Number);
    return params
        .set('from', new Date(year, month - 1, day).toISOString())
        .set('until', new Date(year, month - 1, day + 1).toISOString());
}

export function serviceErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;

    switch (error.status) {
        case 0:
            return 'Der Server ist nicht erreichbar. Prüfe die Verbindung und versuche es erneut.';
        case 400:
            return 'Bitte prüfe deine Eingaben.';
        case 401:
        case 403:
            return 'Du hast keinen Zugriff auf die Bestellaufnahme.';
        case 404:
            return 'Die Position oder das Produkt gibt es nicht mehr. Aktualisiere den Entwurf.';
        case 409:
            return 'Der Tisch ist nicht mehr geöffnet oder der Entwurf wurde gleichzeitig geändert. Aktualisiere den Entwurf.';
        case 422:
            return 'Das Produkt oder ein Extra ist so nicht bestellbar, oder der Entwurf ist voll.';
        case 503:
            return 'Die Tische sind noch nicht angebunden.';
        default:
            return fallback;
    }
}
