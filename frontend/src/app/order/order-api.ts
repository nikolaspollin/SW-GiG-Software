import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import { withGuestToken } from '../shared/guest-access';

export interface OrderedExtra {
    extraId: string;
    name: string;
    quantity: number;
    surcharge: number;
}

// Names and prices as they were when the order was placed
export interface OrderedItem {
    id: string;
    productId: string;
    name: string;
    quantity: number;
    note: string;
    extras: OrderedExtra[];
    unitPrice: number;
    total: number;
}

export interface Order {
    id: string;
    tableName: string;
    source: 'QR' | 'SERVICE';
    submittedAt: string;
    items: OrderedItem[];
    total: number;
    currency: string;
}

export type OrderStatus = 'IN_PROGRESS' | 'DELIVERED' | 'CANCELLED';

export const ORDER_STATUS: Record<OrderStatus, string> = {
    IN_PROGRESS: 'In progress',
    DELIVERED: 'Delivered',
    CANCELLED: 'Cancelled',
};

/** A correction by staff. Quantity 0 removes the item. */
export interface OrderCorrection {
    id: string;
    status: 'PENDING' | 'APPLIED' | 'REJECTED' | 'CANCELLED';
    updatedAt: string;
    changes: {
        itemId: string;
        productName: string;
        previousQuantity: number;
        previousNote: string;
        quantity: number;
        note: string;
    }[];
}

/** A question by staff about the note of an ordered item */
export interface GuestQuestion {
    id: string;
    version: number;
    productName: string;
    note: string;
    question: string;
    // The reply can be edited until it is confirmed.
    status: 'SENT' | 'ANSWERED' | 'CONFIRMED';
    reply: string | null;
}

export interface GuestOrder extends Order {
    status: OrderStatus;
    amendments: OrderCorrection[];
    clarifications: GuestQuestion[];
}

@Service()
export class OrderApi {
    private readonly http = inject(HttpClient);
    private readonly baseUrl = '/api/orders';

    // Orders exactly the cart version the guest saw. Sending the same key and version again
    // returns the existing order instead of ordering twice.
    submit(token: string, submissionKey: string, cartVersion: string) {
        return this.http.post<Order>(
            this.baseUrl,
            { submissionKey, cartVersion },
            withGuestToken(token),
        );
    }

    // All orders of the table, newest first, including those taken by service staff
    getOrders(token: string) {
        return this.http.get<GuestOrder[]>(this.baseUrl, withGuestToken(token));
    }

    getOrder(token: string, orderId: string) {
        return this.http.get<GuestOrder>(
            `${this.baseUrl}/${encodeURIComponent(orderId)}`,
            withGuestToken(token),
        );
    }

    // Sends a reply or replaces the one that is shown. The order itself does not change.
    reply(token: string, { id, version }: GuestQuestion, reply: string) {
        return this.http.put<GuestQuestion>(
            `${this.baseUrl}/clarifications/${id}/reply`,
            { version, reply },
            withGuestToken(token),
        );
    }
}

export function orderErrorMessage(error: unknown): string {
    const detail: unknown = error instanceof HttpErrorResponse ? error.error?.detail : null;
    return typeof detail === 'string'
        ? detail
        : 'Could not reach the restaurant. Please try again.';
}

// crypto.randomUUID() only exists on HTTPS pages, so the UUID (version 4) is built from random bytes.
export function newSubmissionKey(): string {
    const bytes = crypto.getRandomValues(new Uint8Array(16));
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
    return [
        hex.slice(0, 8),
        hex.slice(8, 12),
        hex.slice(12, 16),
        hex.slice(16, 20),
        hex.slice(20),
    ].join('-');
}
