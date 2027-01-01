import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import type { StaffRole } from '../auth/auth-models';

export const STAFF_ROLES: StaffRole[] = ['MANAGER', 'SERVICE', 'KITCHEN', 'BAR'];
export const ROLE_LABELS: Record<StaffRole, string> = {
    MANAGER: 'Leitung',
    SERVICE: 'Service',
    KITCHEN: 'Küche',
    BAR: 'Schänke',
};

export interface StaffFields {
    name: string;
    email: string;
    active: boolean;
    procurementContact: boolean;
    roles: StaffRole[];
}

// Null once the person has chosen a password.
export type InvitationStatus = 'NOT_SENT' | 'SENT' | 'EXPIRED' | null;

export const INVITATION_LABELS: Record<NonNullable<InvitationStatus>, string> = {
    NOT_SENT: 'Einladung nicht gesendet',
    SENT: 'Einladung offen',
    EXPIRED: 'Einladung abgelaufen',
};

export interface StaffMember extends StaffFields {
    id: string;
    invitation: InvitationStatus;
    version: number;
}

export interface StaffFilters {
    name: string;
    role: StaffRole | '';
    active: 'true' | 'false' | '';
}

export interface StaffPage {
    content: StaffMember[];
    page: { number: number; totalPages: number; totalElements: number };
}

/** Calls the staff REST API that only managers may use. */
@Service()
export class StaffApi {
    private readonly http = inject(HttpClient);
    private readonly url = '/api/staff';

    list(filters: StaffFilters, page: number) {
        let params = new HttpParams().set('name', filters.name.trim()).set('page', page);
        if (filters.role) params = params.set('role', filters.role);
        if (filters.active) params = params.set('active', filters.active);
        return this.http.get<StaffPage>(this.url, { params });
    }

    get(id: string) {
        return this.http.get<StaffMember>(`${this.url}/${id}`);
    }

    create(fields: StaffFields) {
        return this.http.post<StaffMember>(this.url, fields);
    }

    update(id: string, version: number, fields: StaffFields) {
        return this.http.put<StaffMember>(`${this.url}/${id}`, { ...fields, version });
    }

    // Sends a new link; the previous one stops working.
    inviteAgain(id: string) {
        return this.http.post<StaffMember>(`${this.url}/${id}/invitation`, null);
    }

    deactivate(id: string) {
        return this.http.delete<void>(`${this.url}/${id}`);
    }
}

// The backend sends German messages for business errors, e.g. a duplicate email.
export function staffErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;
    if (error.status === 0) return 'Der Server ist nicht erreichbar.';
    const body: unknown = error.error;
    if (body && typeof body === 'object' && 'detail' in body && typeof body.detail === 'string') {
        return body.detail;
    }
    return fallback;
}
