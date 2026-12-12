export type StaffRole = 'MANAGER' | 'SERVICE' | 'KITCHEN' | 'BAR';

export interface CurrentStaff {
    id: string;
    name: string;
    email: string;
    roles: StaffRole[];
}
