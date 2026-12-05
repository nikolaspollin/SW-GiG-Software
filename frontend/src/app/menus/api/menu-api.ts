import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import type { CrudApi } from '../../shared/management/crud-api';
import type {
    MenuCategoryRequest,
    MenuCategoryResponse,
    MenuCategoryUpdateRequest,
} from './menu-category-models';
import { MenuRequest, MenuResponse } from './menu-models';

@Service()
export class MenuApi implements CrudApi<MenuResponse, MenuRequest> {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/menus';

    list() {
        return this.http.get<MenuResponse[]>(this.root);
    }

    get(id: string) {
        return this.http.get<MenuResponse>(`${this.root}/${encodeURIComponent(id)}`);
    }

    create(menu: MenuRequest) {
        return this.http.post<MenuResponse>(this.root, menu);
    }

    update(id: string, menu: MenuRequest) {
        return this.http.put<MenuResponse>(`${this.root}/${encodeURIComponent(id)}`, menu);
    }

    /** DELETE archives the menu; the API returns 204 without a response body. */
    delete(id: string) {
        return this.http.delete<void>(`${this.root}/${encodeURIComponent(id)}`);
    }

    listCategories(menuId: string) {
        return this.http.get<MenuCategoryResponse[]>(this.categoriesUrl(menuId));
    }

    addCategories(menuId: string, requests: MenuCategoryRequest[]) {
        return this.http.post<MenuCategoryResponse[]>(this.categoriesUrl(menuId), requests);
    }

    updateCategory(menuId: string, assignmentId: string, request: MenuCategoryUpdateRequest) {
        return this.http.put<MenuCategoryResponse>(
            `${this.categoriesUrl(menuId)}/${encodeURIComponent(assignmentId)}`,
            request,
        );
    }

    removeCategory(menuId: string, assignmentId: string) {
        return this.http.delete<void>(
            `${this.categoriesUrl(menuId)}/${encodeURIComponent(assignmentId)}`,
        );
    }

    // Small path helper
    private categoriesUrl(menuId: string) {
        return `${this.root}/${encodeURIComponent(menuId)}/categories`;
    }
}

const categoryWindowConflict =
    'Category serving time window must be within the menu serving time window';

function problemDetail(body: unknown): string {
    return body && typeof body === 'object' && 'detail' in body && typeof body.detail === 'string'
        ? body.detail
        : '';
}

// Map http error codes to user-friendly messages.
export function menuErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;
    if (error.status === 0) {
        return 'Der Server ist nicht erreichbar. Prüfe die Verbindung und versuche es erneut.';
    }
    if (error.status === 404) {
        return 'Das Menü wurde nicht gefunden. Bitte aktualisiere die Übersicht.';
    }
    if (error.status === 400) {
        return 'Die Angaben sind ungültig. Bitte prüfe Name, Angebotstage und Uhrzeiten.';
    }
    const detail = problemDetail(error.error);
    if (error.status === 409) {
        if (detail === categoryWindowConflict) {
            return 'Ein Zeitfenster einer zugeordneten Kategorie liegt außerhalb der neuen Angebotszeit. Passe zuerst die Zuordnung an.';
        }
        if (detail.includes('overlap')) {
            return 'Das Zeitfenster überschneidet sich mit einem anderen aktiven Menü. Ändere die Angebotstage oder Uhrzeiten oder speichere das Menü als Entwurf.';
        }
        if (detail.includes('archived')) {
            return 'Archivierte Menüs können nicht mehr bearbeitet oder aktiviert werden.';
        }
    }
    return detail || fallback;
}

export function menuCategoryErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;
    if (error.status === 0) {
        return 'Der Server ist nicht erreichbar. Prüfe die Verbindung und versuche es erneut.';
    }
    if (error.status === 400) {
        return 'Bitte prüfe die Positionen und Zeitfenster der Zuordnungen.';
    }
    const detail = problemDetail(error.error);
    if (error.status === 404) {
        if (detail === 'Menu not found') {
            return 'Das Menü wurde nicht gefunden. Bitte aktualisiere die Übersicht.';
        }
        return 'Die Kategorie oder Zuordnung wurde nicht mehr gefunden. Lade die Daten erneut.';
    }
    if (error.status === 409) {
        if (detail.startsWith('Display order is already used')) {
            return 'Die Position ist in diesem Menü bereits belegt. Wähle eine freie Position.';
        }
        if (detail === categoryWindowConflict) {
            return 'Das Zeitfenster muss vollständig innerhalb der aktuellen Angebotszeit des Menüs liegen.';
        }
        if (detail.startsWith('Category is already assigned')) {
            return 'Eine der ausgewählten Kategorien ist bereits zugeordnet. Lade die Daten erneut.';
        }
        if (detail.startsWith('Archived categories')) {
            return 'Eine der ausgewählten Kategorien ist inzwischen archiviert.';
        }
        if (detail.startsWith('Archived menus')) {
            return 'Die Zuordnungen eines archivierten Menüs sind schreibgeschützt.';
        }
        return 'Die Zuordnungen wurden inzwischen geändert. Lade die Daten erneut.';
    }
    return fallback;
}
