import type { Allergen } from '../../allergens/api/allergen-models';

interface GuestMenuProductResponse {
    id: string;
    name: string;
    description: string | null;
    price: number;
    available: boolean;
    allergens: Allergen[];
}

interface GuestMenuCategoryResponse {
    id: string;
    name: string;
    products: GuestMenuProductResponse[];
}

export interface GuestMenuResponse {
    menu: { id: string; name: string } | null;
    categories: GuestMenuCategoryResponse[];
    allergenOptions: Allergen[];
    page: {
        number: number;
        size: number;
        totalElements: number;
        totalPages: number;
    };
}
