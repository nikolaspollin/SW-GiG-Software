import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import { of, switchMap, type Observable } from 'rxjs';

export type SessionStatus = 'OPEN' | 'CLOSED' | 'CANCELLED';
export type TokenState = 'ACTIVE' | 'EXPIRED' | 'REVOKED';

export interface DiningSession {
    id: string;
    tableId: string;
    tableLabel: string;
    roomId: string;
    roomName: string;
    tableCapacity: number;
    guestCount: number;
    status: SessionStatus;
    openedAt: string;
    endedAt: string | null;
    version: number;
}

export interface AccessToken {
    id: string;
    sessionId: string;
    tableId: string;
    tableLabel: string;
    roomId: string;
    roomName: string;
    state: TokenState;
    link: string | null;
    createdAt: string;
    revokedAt: string | null;
}

export interface SessionFilters {
    roomId: string;
    status: SessionStatus | '';
    date: string;
}

export interface TokenFilters {
    roomId: string;
    active: 'true' | 'false' | '';
}

export interface Page<T> {
    content: T[];
    page: { number: number; totalPages: number; totalElements: number };
}

export interface RoomOption {
    id: string;
    name: string;
    active: boolean;
}

export interface TableOption {
    id: string;
    roomName: string;
    label: string;
    capacity: number;
}

// Service and managers change the same visits on different devices, so open pages reload this often.
export const REFRESH_INTERVAL_MS = 5000;

export const SESSION_STATUS_LABELS: Record<SessionStatus, string> = {
    OPEN: 'Offen',
    CLOSED: 'Geschlossen',
    CANCELLED: 'Storniert',
};

export const TOKEN_STATE_LABELS: Record<TokenState, string> = {
    ACTIVE: 'Gültig',
    EXPIRED: 'Besuch beendet',
    REVOKED: 'Widerrufen',
};

/** Calls the REST API for dining sessions (US06) and the QR access tokens of each visit (US05). */
@Service()
export class DiningApi {
    private readonly http = inject(HttpClient);

    listRooms() {
        return this.http.get<RoomOption[]>('/api/rooms');
    }

    // Guests can only sit at active tables; 50 is the largest page the table search allows.
    listActiveTables() {
        const params = new HttpParams().set('active', true).set('size', 50);
        return this.http.get<Page<TableOption>>('/api/tables', { params });
    }

    searchSessions(filters: SessionFilters, page: number) {
        let params = new HttpParams().set('page', page);
        if (filters.roomId) params = params.set('roomId', filters.roomId);
        if (filters.status) params = params.set('status', filters.status);
        if (filters.date) params = params.set('date', filters.date);
        return loadExistingPage(page, (number) =>
            this.http.get<Page<DiningSession>>('/api/dining-sessions', {
                params: params.set('page', number),
            }),
        );
    }

    openSession(tableId: string, guestCount: number) {
        return this.http.post<DiningSession>('/api/dining-sessions', { tableId, guestCount });
    }

    getSession(id: string) {
        return this.http.get<DiningSession>(`/api/dining-sessions/${id}`);
    }

    changeGuestCount(id: string, version: number, guestCount: number) {
        return this.http.put<DiningSession>(`/api/dining-sessions/${id}`, { version, guestCount });
    }

    endSession(id: string, status: 'CLOSED' | 'CANCELLED') {
        return this.http.put<DiningSession>(`/api/dining-sessions/${id}/status`, { status });
    }

    searchTokens(filters: TokenFilters, page: number) {
        let params = new HttpParams().set('page', page);
        if (filters.roomId) params = params.set('roomId', filters.roomId);
        if (filters.active) params = params.set('active', filters.active);
        return loadExistingPage(page, (number) =>
            this.http.get<Page<AccessToken>>('/api/access-tokens', {
                params: params.set('page', number),
            }),
        );
    }

    currentToken(sessionId: string) {
        return this.http.get<AccessToken>(`/api/dining-sessions/${sessionId}/access-token`);
    }

    issueToken(sessionId: string) {
        return this.http.post<AccessToken>(`/api/dining-sessions/${sessionId}/access-tokens`, {});
    }

    rotateToken(id: string) {
        return this.http.post<AccessToken>(`/api/access-tokens/${id}/rotation`, {});
    }

    revokeToken(id: string) {
        return this.http.delete<void>(`/api/access-tokens/${id}`);
    }
}

// Ending a visit or revoking a code can remove the last entry of a page, so the requested page can be gone.
function loadExistingPage<T>(
    page: number,
    load: (page: number) => Observable<Page<T>>,
): Observable<Page<T>> {
    return load(page).pipe(
        switchMap((result) =>
            page > 0 && page >= result.page.totalPages
                ? load(Math.max(0, result.page.totalPages - 1))
                : of(result),
        ),
    );
}

/** URL of the QR image; the browser sends the session cookie, so an <img> can load it directly. */
export function qrImageUrl(token: AccessToken): string {
    return `/api/access-tokens/${token.id}/qr`;
}

// The backend sends German messages for business errors, e.g. a table that is already occupied.
export function diningErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;
    if (error.status === 0) return 'Der Server ist nicht erreichbar.';
    const body: unknown = error.error;
    if (body && typeof body === 'object' && 'detail' in body && typeof body.detail === 'string') {
        return body.detail;
    }
    return fallback;
}
