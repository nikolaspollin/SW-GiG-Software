import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import { onDay, Page, serviceErrorMessage } from './service-draft-api';

export type AmendmentStatus = 'PENDING' | 'APPLIED' | 'REJECTED' | 'CANCELLED';

export const AMENDMENT_STATUS: Record<AmendmentStatus, string> = {
    PENDING: 'Wartet auf Freigabe',
    APPLIED: 'Übernommen',
    REJECTED: 'Abgelehnt',
    CANCELLED: 'Zurückgezogen',
};

// Quantity 0 removes the item.
export interface ItemChange {
    itemId: string;
    quantity: number;
    note: string;
}

export interface AmendmentInput {
    reason: string;
    changes: ItemChange[];
}

export interface Amendment extends AmendmentInput {
    id: string;
    version: number;
    sessionId: string;
    tableName: string;
    status: AmendmentStatus;
    author: string;
    createdAt: string;
    history: {
        action: 'CREATED' | 'EDITED' | 'APPROVED' | 'REJECTED' | 'APPLIED' | 'CANCELLED';
        author: string;
        at: string;
        reason: string;
        // One line per changed item
        details: string;
    }[];
}

export interface AmendmentFilters {
    tableName: string;
    status: AmendmentStatus | '';
    // Day of creation as yyyy-MM-dd, empty for all days
    date: string;
    sort: 'createdAt,desc' | 'createdAt,asc';
}

@Service()
export class AmendmentApi {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/service';

    search({ tableName, status, date, sort }: AmendmentFilters, page: number) {
        let params = new HttpParams({ fromObject: { page, sort, tableName: tableName.trim() } });
        if (status) params = params.set('status', status);
        return this.http.get<Page<Amendment>>(`${this.root}/amendments`, {
            params: onDay(params, date),
        });
    }

    create(orderId: string, input: AmendmentInput) {
        return this.http.post<Amendment>(`${this.root}/orders/${orderId}/amendments`, input);
    }

    edit({ id, version }: Amendment, input: AmendmentInput) {
        return this.http.put<Amendment>(`${this.root}/amendments/${id}`, { version, ...input });
    }

    cancel({ id }: Amendment) {
        return this.http.delete<Amendment>(`${this.root}/amendments/${id}`);
    }
}

export function amendmentErrorMessage(error: unknown, fallback: string): string {
    // For these the server says in German which item or rule is the problem.
    const explained =
        error instanceof HttpErrorResponse && [404, 409, 422].includes(error.status)
            ? error.error?.detail
            : null;
    return explained ?? serviceErrorMessage(error, fallback);
}
