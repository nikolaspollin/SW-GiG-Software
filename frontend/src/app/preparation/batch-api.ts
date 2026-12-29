import { HttpClient } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import type { StationPage } from './preparation-api';

export interface BatchItem {
    ticketId: string;
    itemId: string;
    tableName: string;
    quantity: number;
}

export interface Batch {
    id: string;
    version: number;
    status: 'DRAFT' | 'APPROVED' | 'DISCARDED';
    productId: string;
    productName: string;
    items: BatchItem[];
    lastChange: { staffName: string; changedAt: string; action: string };
}

export interface BatchPage {
    content: Batch[];
    page: StationPage['page'];
}

@Service()
export class BatchApi {
    private readonly http = inject(HttpClient);

    private url(station: string) {
        return `/api/preparation-stations/${station}/batches`;
    }

    search(station: string, product: string, status: string, page: number) {
        return this.http.get<BatchPage>(this.url(station), { params: { product, status, page } });
    }

    suggest(station: string) {
        return this.http.post<Batch>(this.url(station), {});
    }

    choices(station: string, { id, version }: Batch) {
        return this.http.get<BatchItem[]>(`${this.url(station)}/${id}/choices`, {
            params: { version },
        });
    }

    edit(station: string, { id, version }: Batch, itemIds: string[]) {
        return this.http.put<void>(`${this.url(station)}/${id}`, { version, itemIds });
    }

    approve(station: string, { id, version }: Batch) {
        return this.http.post<void>(
            `${this.url(station)}/${id}/approve`,
            {},
            { params: { version } },
        );
    }

    discard(station: string, { id, version }: Batch) {
        return this.http.delete<void>(`${this.url(station)}/${id}`, { params: { version } });
    }

    remove(station: string, { id, version }: Batch, item: BatchItem) {
        return this.http.delete<void>(`${this.url(station)}/${id}/items/${item.itemId}`, {
            params: { version },
        });
    }
}
