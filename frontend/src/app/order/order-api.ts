import { HttpClient } from '@angular/common/http';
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
        return this.http.get<Order[]>(this.baseUrl, withGuestToken(token));
    }

    getOrder(token: string, orderId: string) {
        return this.http.get<Order>(
            `${this.baseUrl}/${encodeURIComponent(orderId)}`,
            withGuestToken(token),
        );
    }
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
