import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';

export interface RoomFields {
    name: string;
    description: string | null;
    active: boolean;
}

export interface Room extends RoomFields {
    id: string;
    activeTables: number;
    version: number;
}

export interface TableFields {
    label: string;
    capacity: number;
    active: boolean;
}

export interface DiningTable extends TableFields {
    id: string;
    roomId: string;
    roomName: string;
    version: number;
}

export interface TableFilters {
    roomId: string;
    minCapacity: number | null;
    active: 'true' | 'false' | '';
}

export interface TablePage {
    content: DiningTable[];
    page: { number: number; totalPages: number; totalElements: number };
}

/** Calls the REST API for rooms and their tables (1:N below /api/rooms/{roomId}/tables). */
@Service()
export class FloorApi {
    private readonly http = inject(HttpClient);

    listRooms() {
        return this.http.get<Room[]>('/api/rooms');
    }

    getRoom(id: string) {
        return this.http.get<Room>(`/api/rooms/${id}`);
    }

    createRoom(fields: RoomFields) {
        return this.http.post<Room>('/api/rooms', fields);
    }

    updateRoom(id: string, version: number, fields: RoomFields) {
        return this.http.put<Room>(`/api/rooms/${id}`, { ...fields, version });
    }

    retireRoom(id: string) {
        return this.http.delete<void>(`/api/rooms/${id}`);
    }

    searchTables(filters: TableFilters, page: number) {
        let params = new HttpParams().set('page', page);
        if (filters.roomId) params = params.set('roomId', filters.roomId);
        if (filters.minCapacity) params = params.set('minCapacity', filters.minCapacity);
        if (filters.active) params = params.set('active', filters.active);
        return this.http.get<TablePage>('/api/tables', { params });
    }

    getTable(roomId: string, tableId: string) {
        return this.http.get<DiningTable>(`/api/rooms/${roomId}/tables/${tableId}`);
    }

    createTable(roomId: string, fields: TableFields) {
        return this.http.post<DiningTable>(`/api/rooms/${roomId}/tables`, fields);
    }

    updateTable(roomId: string, tableId: string, version: number, fields: TableFields) {
        return this.http.put<DiningTable>(`/api/rooms/${roomId}/tables/${tableId}`, { ...fields, version });
    }

    retireTable(roomId: string, tableId: string) {
        return this.http.delete<void>(`/api/rooms/${roomId}/tables/${tableId}`);
    }
}

// The backend sends German messages for business errors, e.g. a duplicate table label.
export function floorErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;
    if (error.status === 0) return 'Der Server ist nicht erreichbar.';
    const body: unknown = error.error;
    if (body && typeof body === 'object' && 'detail' in body && typeof body.detail === 'string') {
        return body.detail;
    }
    return fallback;
}
