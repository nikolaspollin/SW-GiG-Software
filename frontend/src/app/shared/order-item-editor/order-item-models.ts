import type { Allergen } from '../../allergens/api/allergen-models';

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
    allergens: Allergen[];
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
    allergens: Allergen[];
    unitPrice: number | null;
    total: number | null;
    errors: string[];
}
