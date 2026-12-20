import { HttpClient } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import { withGuestToken } from './guest-access';

export interface Extra {
    id: string;
    name: string;
    surcharge: number;
    maximumQuantity: number;
}

export interface Product {
    id: string;
    name: string;
    price: number;
    active: boolean;
    available: boolean;
    extras: Record<string, Extra>;
}

export interface ItemInput {
    productId: string;
    quantity: number;
    note: string;
    extras: { extraId: string; quantity: number }[];
}

export interface CartItem {
    id: string;
    productId: string;
    name: string;
    quantity: number;
    note: string;
    extras: { extraId: string; name: string; quantity: number; surcharge: number | null }[];
    unitPrice: number | null;
    total: number | null;
    errors: string[];
}

export interface Cart {
    id: string | null;
    items: CartItem[];
    // null while at least one item is no longer valid
    total: number | null;
    currency: string;
    canSubmit: boolean;
    // Changes whenever anything shown in the cart changes. Orders are placed for this version only.
    version: string;
}

@Service()
export class CartApi {
    private readonly http = inject(HttpClient);
    private readonly baseUrl = '/api/order-drafts';

    getCart(token: string) {
        return this.http.get<Cart>(`${this.baseUrl}/current`, withGuestToken(token));
    }

    getProduct(token: string, productId: string) {
        return this.http.get<Product>(
            `${this.baseUrl}/products/${encodeURIComponent(productId)}`,
            withGuestToken(token),
        );
    }

    addItem(token: string, item: ItemInput) {
        return this.http.post<Cart>(`${this.baseUrl}/current/items`, item, withGuestToken(token));
    }

    updateItem(token: string, itemId: string, item: ItemInput) {
        return this.http.put<Cart>(
            `${this.baseUrl}/current/items/${encodeURIComponent(itemId)}`,
            item,
            withGuestToken(token),
        );
    }

    removeItem(token: string, itemId: string) {
        return this.http.delete<Cart>(
            `${this.baseUrl}/current/items/${encodeURIComponent(itemId)}`,
            withGuestToken(token),
        );
    }

    validate(token: string) {
        return this.http.post<Cart>(`${this.baseUrl}/current/validate`, {}, withGuestToken(token));
    }
}
