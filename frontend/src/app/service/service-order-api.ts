import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import type { Cart } from '../cart/cart-api';
import type { Order } from '../order/order-api';
import type { Amendment } from './amendment-api';
import type { Clarification } from './clarification-api';
import { serviceErrorMessage } from './service-draft-api';

export interface ServiceOrder {
    order: Order;
    // null if the guest did not ask for a confirmation by email
    receipt: { email: string; status: 'PENDING' | 'SENT' | 'FAILED' } | null;
    amendments: Amendment[];
    clarifications: Clarification[];
}

@Service()
export class ServiceOrderApi {
    private readonly http = inject(HttpClient);

    // Sending the same key and version again returns the existing order instead of ordering twice.
    submit(
        sessionId: string,
        submissionKey: string,
        cartVersion: string,
        receiptEmail: string | null,
    ) {
        return this.http.post<ServiceOrder>(this.url(sessionId), {
            submissionKey,
            cartVersion,
            receiptEmail,
        });
    }

    listOrders(sessionId: string) {
        return this.http.get<ServiceOrder[]>(this.url(sessionId));
    }

    private url(sessionId: string) {
        return `/api/service/tables/${encodeURIComponent(sessionId)}/orders`;
    }
}

// The draft as it is now, if it changed before the order was placed
export function changedDraft(error: unknown): Cart | null {
    return error instanceof HttpErrorResponse && error.status === 409
        ? (error.error?.cart ?? null)
        : null;
}

export function submitErrorMessage(error: unknown): string {
    if (changedDraft(error)) {
        return 'Der Entwurf wurde inzwischen geändert. Es wurde nichts bestellt. Bitte prüfen und erneut abschicken.';
    }
    if (error instanceof HttpErrorResponse && error.status === 422) {
        const names: string[] = error.error?.unavailableItems ?? [];
        return names.length
            ? `Zurzeit nicht möglich: ${names.join(', ')}. Es wurde nichts bestellt. Bitte entfernen und erneut abschicken.`
            : 'Der Entwurf ist leer oder nicht mehr bestellbar. Aktualisiere den Entwurf.';
    }
    return serviceErrorMessage(error, 'Die Bestellung konnte nicht abgeschickt werden.');
}
