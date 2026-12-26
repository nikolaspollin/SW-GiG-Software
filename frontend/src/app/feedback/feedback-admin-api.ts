import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import type { Page } from '../service/service-draft-api';

export type FollowUpStatus = 'OPEN' | 'IN_PROGRESS' | 'DONE' | 'CANCELLED';
export type OpenFollowUpStatus = Exclude<FollowUpStatus, 'CANCELLED'>;

export const FOLLOW_UP_STATUS: Record<FollowUpStatus, string> = {
    OPEN: 'Offen',
    IN_PROGRESS: 'In Arbeit',
    DONE: 'Erledigt',
    CANCELLED: 'Storniert',
};

export interface FollowUp {
    id: string;
    version: number;
    feedbackId: string;
    tableName: string | null;
    rating: number;
    feedbackText: string | null;
    assigneeId: string;
    assigneeName: string;
    status: FollowUpStatus;
    note: string;
    // Calendar day as yyyy-MM-dd
    dueDate: string;
    createdBy: string;
    createdAt: string;
    updatedAt: string;
}

export interface ManagedFeedback {
    id: string;
    tableName: string | null;
    rating: number;
    text: string | null;
    createdAt: string;
    updatedAt: string;
    followUps: FollowUp[];
}

export interface Assignee {
    id: string;
    name: string;
}

export type FeedbackSort = 'createdAt,desc' | 'createdAt,asc' | 'rating,desc' | 'rating,asc';

export interface FeedbackFilters {
    tableName: string;
    rating: '' | '1' | '2' | '3' | '4' | '5';
    // Calendar days as yyyy-MM-dd in the browser's time zone, empty for no limit
    from: string;
    until: string;
    sort: FeedbackSort;
}

export interface FollowUpFilters {
    status: FollowUpStatus | '';
}

export interface FollowUpInput {
    assigneeId: string;
    status: OpenFollowUpStatus;
    dueDate: string;
    note: string;
}

/** Calls the staff feedback and follow-up REST API. */
@Service()
export class FeedbackAdminApi {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/service';

    searchFeedback(filters: FeedbackFilters, page: number) {
        let params = new HttpParams().set('page', page).set('sort', filters.sort);
        const tableName = filters.tableName.trim();
        if (tableName) params = params.set('tableName', tableName);
        if (filters.rating) params = params.set('rating', filters.rating);
        params = withDateRange(params, filters.from, filters.until);
        return this.http.get<Page<ManagedFeedback>>(`${this.root}/feedback`, { params });
    }

    searchFollowUps(filters: FollowUpFilters, page: number) {
        let params = new HttpParams().set('page', page);
        if (filters.status) params = params.set('status', filters.status);
        return this.http.get<Page<FollowUp>>(`${this.root}/follow-ups`, { params });
    }

    assignees() {
        return this.http.get<Assignee[]>(`${this.root}/follow-ups/assignees`);
    }

    createFollowUp(feedbackId: string, input: FollowUpInput) {
        return this.http.post<FollowUp>(
            `${this.root}/feedback/${encodeURIComponent(feedbackId)}/follow-ups`,
            input,
        );
    }

    editFollowUp(followUp: FollowUp, input: FollowUpInput) {
        return this.http.put<FollowUp>(
            `${this.root}/follow-ups/${encodeURIComponent(followUp.id)}`,
            { version: followUp.version, ...input },
        );
    }

    cancelFollowUp(followUp: FollowUp) {
        return this.http.delete<FollowUp>(
            `${this.root}/follow-ups/${encodeURIComponent(followUp.id)}`,
        );
    }
}

function withDateRange(params: HttpParams, from: string, until: string): HttpParams {
    if (from) params = params.set('from', localDay(from));
    if (until) {
        const [year, month, day] = until.split('-').map(Number);
        params = params.set('until', new Date(year, month - 1, day + 1).toISOString());
    }
    return params;
}

function localDay(date: string): string {
    const [year, month, day] = date.split('-').map(Number);
    return new Date(year, month - 1, day).toISOString();
}

// The backend sends German messages for business errors like a stale follow-up version.
export function feedbackErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;
    if (error.status === 0) {
        return 'Der Server ist nicht erreichbar. Prüfe die Verbindung und versuche es erneut.';
    }
    const body: unknown = error.error;
    if (body && typeof body === 'object' && 'detail' in body && typeof body.detail === 'string') {
        return body.detail;
    }
    switch (error.status) {
        case 400:
            return 'Bitte prüfe deine Eingaben.';
        case 401:
        case 403:
            return 'Du hast keinen Zugriff auf das Feedback.';
        case 404:
            return 'Der Eintrag wurde nicht gefunden.';
        case 409:
            return 'Der Eintrag wurde inzwischen geändert. Bitte aktualisiere und versuche es erneut.';
        case 422:
            return 'Die Eingaben sind so nicht möglich.';
        default:
            return fallback;
    }
}
