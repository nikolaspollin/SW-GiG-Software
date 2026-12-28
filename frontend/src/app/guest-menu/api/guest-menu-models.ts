interface GuestMenuProductResponse {
    id: string;
    name: string;
    description: string | null;
    price: number;
    available: boolean;
}

interface GuestMenuCategoryResponse {
    id: string;
    name: string;
    products: GuestMenuProductResponse[];
}

export interface GuestMenuResponse {
    menu: { id: string; name: string } | null;
    categories: GuestMenuCategoryResponse[];
    page: {
        number: number;
        size: number;
        totalElements: number;
        totalPages: number;
    };
}
