import type { CategoryResponse } from '../../categories/api/category-models';
import type { ServingTimeWindow } from './menu-models';

export interface MenuCategoryUpdateRequest {
    displayOrder: number;
    servingTimeWindow: ServingTimeWindow | null;
}

export interface MenuCategoryRequest extends MenuCategoryUpdateRequest {
    categoryId: string;
}

export interface MenuCategoryResponse extends MenuCategoryUpdateRequest {
    id: string;
    category: CategoryResponse;
}
