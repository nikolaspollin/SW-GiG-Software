import type { CategoryResponse } from '../../categories/api/category-models';
import type { LifecycleStatus } from '../../shared/lifecycle-status';

export type EditableProductStatus = Exclude<LifecycleStatus, 'ARCHIVED'>;

export interface ProductRequest {
    name: string;
    description: string | null;
    price: number;
    lifecycleStatus: EditableProductStatus;
    available: boolean;
    categoryId: string;
}

export interface ProductResponse {
    id: string;
    name: string;
    description: string | null;
    price: number;
    lifecycleStatus: LifecycleStatus;
    available: boolean;
    category: CategoryResponse;
}

export interface CategoryProductResponse {
    id: string;
    name: string;
    lifecycleStatus: LifecycleStatus;
}
