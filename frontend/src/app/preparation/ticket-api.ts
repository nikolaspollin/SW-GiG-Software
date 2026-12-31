import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import { catchError, map, of, switchMap } from 'rxjs';
import type { Station, StationPage } from './preparation-api';

export type TicketStatus = 'QUEUED' | 'IN_PROGRESS' | 'READY' | 'DELIVERED' | 'CANCELLED';

export interface QueueStation extends Pick<
    Station,
    'id' | 'name' | 'type' | 'active' | 'acceptingOrders'
> {
    canPrepare: boolean;
    assigned: boolean;
}

export interface QueueAccess {
    stations: QueueStation[];
    manager: boolean;
    service: boolean;
}

export interface Ticket {
    id: string;
    orderId: string;
    stationName: string;
    tableName: string;
    submittedAt: string;
    openMinutes: number | null;
    status: TicketStatus;
    urgent: boolean;
    cancellationReason: string | null;
    shortage: Shortage | null;
    items: {
        orderItemId: string;
        productId: string;
        productName: string;
        quantity: number;
        extras: string | null;
        note: string | null;
    }[];
}

export interface ShortageInput {
    reason: string;
    itemIds: string[];
}

export interface Shortage {
    id: string;
    version: number;
    ticketId: string;
    tableName: string;
    stationName: string;
    reason: string;
    items: {
        itemId: string;
        productName: string;
        quantity: number;
        remaining: number;
        extras: string | null;
        note: string | null;
    }[];
    reportedBy: string;
    reportedAt: string;
    status: 'OPEN' | 'WITHDRAWN' | 'RESUMED' | 'CORRECTED';
    decidedBy: string | null;
    decidedAt: string | null;
}

export interface StationAmendment {
    id: string;
    version: number;
    ticketId: string;
    author: string;
    reason: string;
    // One line per changed item of the ticket
    changes: string;
}

export interface TicketFilters {
    tableName: string;
    status: TicketStatus | 'OPEN' | '';
    from: string;
    until: string;
}

export interface TicketPage {
    content: Ticket[];
    page: StationPage['page'];
    station?: Station;
    canChangeAvailability?: boolean;
}

@Service()
export class TicketApi {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/preparation-tickets';

    access() {
        return this.http.get<QueueAccess>(`${this.root}/stations`);
    }

    list(station: QueueStation | null, filters: TicketFilters, page: number) {
        const tableName = filters.tableName.trim();
        let params = new HttpParams().set('tableName', tableName).set('page', page);
        if (!station) return this.http.get<TicketPage>(`${this.root}/ready`, { params });
        if (filters.status === 'OPEN' && !tableName && !filters.from && !filters.until) {
            return this.http.get<TicketPage>(`${this.root}/open`, {
                params: { stationId: station.id },
            });
        }
        params = params.set('stationId', station.id);
        if (filters.status) {
            const status = filters.status === 'OPEN' ? 'QUEUED,IN_PROGRESS,READY' : filters.status;
            params = params.set('status', status);
        }
        if (filters.from) params = params.set('from', new Date(filters.from).toISOString());
        if (filters.until) params = params.set('until', new Date(filters.until).toISOString());
        return this.http.get<TicketPage>(this.root, { params });
    }

    shortages(params: { tableName: string; status: string; sort: string; page: number }) {
        return this.http.get<{ content: Shortage[]; page: StationPage['page'] }>(
            `${this.root}/shortages`,
            { params },
        );
    }

    report(ticket: Ticket, body: ShortageInput) {
        const url = `${this.root}/${ticket.id}/shortages`;
        const current = ticket.shortage;
        return current
            ? this.http.put<void>(`${url}/${current.id}`, body, {
                  params: { version: current.version },
              })
            : this.http.post<Shortage>(url, body).pipe(map(() => undefined));
    }

    withdraw({ ticketId, id, version }: Shortage) {
        return this.http.delete<void>(`${this.root}/${ticketId}/shortages/${id}`, {
            params: { version },
        });
    }

    decide({ id, version }: Shortage, remaining: Record<string, number>) {
        return this.http.post<void>(`${this.root}/shortages/${id}/decision`, {
            version,
            remaining,
        });
    }

    // Corrections of started tickets that this station has to decide
    amendments(station: QueueStation | null) {
        if (!station?.canPrepare) return of([]);
        return this.http.get<StationAmendment[]>(`${this.root}/amendments`, {
            params: { stationId: station.id },
        });
    }

    approve({ id, ticketId, version }: StationAmendment) {
        return this.http.post<void>(`${this.root}/${ticketId}/amendments/${id}/approval`, {
            version,
        });
    }

    reject({ id, ticketId, version }: StationAmendment, reason: string) {
        return this.http.post<void>(`${this.root}/${ticketId}/amendments/${id}/rejection`, {
            version,
            reason,
        });
    }

    changeStatus(id: string, status: TicketStatus) {
        return this.http.put<void>(`${this.root}/${id}/status`, { status });
    }

    deliver(ticket: Ticket) {
        const url = `${this.root}/orders/${ticket.orderId}/status`;
        return this.changeStatus(ticket.id, 'DELIVERED').pipe(
            switchMap(() =>
                this.http
                    .get<{ status: 'IN_PROGRESS' | 'DELIVERED' | 'CANCELLED' }>(url, {
                        timeout: 3000,
                    })
                    .pipe(catchError(() => of(null))),
            ),
        );
    }

    changePriority(id: string, urgent: boolean, reason?: string) {
        return this.http.put<void>(`${this.root}/${id}/priority`, { urgent, reason });
    }

    cancel(id: string, reason: string) {
        return this.http.delete<void>(`${this.root}/${id}`, { body: { reason } });
    }

    reassign(id: string, stationId: string) {
        return this.http.put<void>(`${this.root}/${id}/station`, { stationId });
    }
}
