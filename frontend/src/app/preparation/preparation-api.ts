import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';

export type StationType = 'KITCHEN' | 'BAR';
export type RoutingTarget = 'PRODUCT' | 'CATEGORY';

export interface RoutingOption {
    id: string;
    label: string;
    archived: boolean;
}

interface StaffOption {
    id: string;
    name: string;
    email: string;
    type: StationType;
}

export type StationOptions = Record<RoutingTarget, RoutingOption[] | null> & {
    staff: StaffOption[] | null;
};

export interface StationFields {
    name: string;
    type: StationType;
    active: boolean;
    acceptingOrders: boolean;
    capacity: number;
    staffIds?: string[];
}

export interface Station extends StationFields {
    id: string;
    openTickets: number;
}

export interface RuleFields {
    targetType: RoutingTarget;
    targetId: string;
    active: boolean;
}

export interface RoutingRule extends RuleFields {
    id: string;
    stationId: string;
}

export interface StationDetails {
    station: Station;
    routingRules: RoutingRule[];
    staffIds: string[];
}

export interface StationFilters {
    name: string;
    type: StationType | '';
    active: 'true' | 'false' | '';
    targetId: string;
}

export interface StationPage {
    content: Station[];
    page: { number: number; totalPages: number; totalElements: number };
}

@Service()
export class PreparationApi {
    private readonly http = inject(HttpClient);
    private readonly stations = '/api/preparation-stations';
    private readonly rules = '/api/station-routing-rules';

    list(filters: StationFilters, page: number) {
        let params = new HttpParams().set('name', filters.name.trim()).set('page', page);
        if (filters.type) params = params.set('type', filters.type);
        if (filters.active) params = params.set('active', filters.active);
        if (filters.targetId) params = params.set('targetId', filters.targetId.trim());
        return this.http.get<StationPage>(this.stations, { params });
    }

    getStation(id: string) {
        return this.http.get<StationDetails>(`${this.stations}/${id}`);
    }

    staffOptions() {
        return this.http.get<StaffOption[]>(`${this.stations}/staff`);
    }

    changeAvailability(id: string, fields: Pick<StationFields, 'acceptingOrders' | 'capacity'>) {
        return this.http.put<void>(`${this.stations}/${id}/availability`, fields);
    }

    productOptions() {
        return this.http.get<RoutingOption[]>(`${this.rules}/products`);
    }

    saveStation(fields: StationFields, id: string | null) {
        return id
            ? this.http.put<Station>(`${this.stations}/${id}`, fields)
            : this.http.post<Station>(this.stations, fields);
    }

    saveRule(fields: RuleFields, stationId: string, id: string | null) {
        const request = { ...fields, stationId };
        return id
            ? this.http.put<RoutingRule>(`${this.rules}/${id}`, request)
            : this.http.post<RoutingRule>(this.rules, request);
    }

    deleteRule(id: string) {
        return this.http.delete<void>(`${this.rules}/${id}`);
    }
}

export function preparationErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;
    if (error.status === 0) return 'Der Server ist nicht erreichbar.';
    if (error.status === 401) return 'Bitte als Mitarbeiter anmelden.';
    const body: unknown = error.error;
    if (body && typeof body === 'object' && 'detail' in body && typeof body.detail === 'string') {
        return body.detail;
    }
    return fallback;
}
