import type { Extra, ExtraRequest } from '../../shared/extras/extra-models';
import type { LifecycleStatus } from '../../shared/lifecycle-status';

export type EditableCategoryStatus = Exclude<LifecycleStatus, 'ARCHIVED'>;

export interface CategoryRequest {
    displayName: string;
    internalName: string;
    lifecycleStatus: EditableCategoryStatus;
    extras: ExtraRequest[];
}

export interface CategoryResponse {
    id: string;
    displayName: string;
    internalName: string;
    lifecycleStatus: LifecycleStatus;
    extras: Extra[];
}
