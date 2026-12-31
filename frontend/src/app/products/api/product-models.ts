import type { Allergen } from '../../allergens/api/allergen-models';
import type { CategoryResponse } from '../../categories/api/category-models';
import type { Extra, ExtraRequest } from '../../shared/extras/extra-models';
import type { LifecycleStatus } from '../../shared/lifecycle-status';

export type EditableProductStatus = Exclude<LifecycleStatus, 'ARCHIVED'>;

export interface ProductRequest {
    name: string;
    description: string | null;
    price: number;
    lifecycleStatus: EditableProductStatus;
    available: boolean;
    categoryId: string;
    allergenIds?: string[];
    extras: ExtraRequest[];
}

export interface ProductResponse {
    id: string;
    name: string;
    description: string | null;
    price: number;
    lifecycleStatus: LifecycleStatus;
    available: boolean;
    category: CategoryResponse;
    allergens: Allergen[];
    extras: Extra[];
}

export interface ProductFilters {
    name: string;
    lifecycleStatus: LifecycleStatus | '';
    available: 'true' | 'false' | '';
}

export interface ProductPageResponse {
    content: ProductResponse[];
    page: {
        number: number;
        size: number;
        totalElements: number;
        totalPages: number;
    };
}

export interface CategoryProductResponse {
    id: string;
    name: string;
    lifecycleStatus: LifecycleStatus;
}
