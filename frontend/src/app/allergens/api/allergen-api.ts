import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import type { CrudApi } from '../../shared/management/crud-api';
import type { Allergen, AllergenRequest } from './allergen-models';

@Service()
export class AllergenApi implements CrudApi<Allergen, AllergenRequest> {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/allergens';

    list() {
        return this.http.get<Allergen[]>(this.root);
    }

    get(id: string) {
        return this.http.get<Allergen>(`${this.root}/${encodeURIComponent(id)}`);
    }

    create(allergen: AllergenRequest) {
        return this.http.post<Allergen>(this.root, allergen);
    }

    update(id: string, allergen: AllergenRequest) {
        return this.http.put<Allergen>(`${this.root}/${encodeURIComponent(id)}`, allergen);
    }

    delete(id: string) {
        return this.http.delete<void>(`${this.root}/${encodeURIComponent(id)}`);
    }
}

export function allergenErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;

    if (error.status === 0) return 'Der Server ist nicht erreichbar.';
    if (error.status === 404) {
        return 'Das Allergen wurde nicht gefunden. Bitte aktualisiere die Übersicht.';
    }
    if (error.status === 400) return 'Bitte gib einen Namen mit 1 bis 100 Zeichen ein.';
    if (error.status !== 409) return fallback;

    const body: unknown = error.error;
    const detail = body && typeof body === 'object' && 'detail' in body ? body.detail : null;

    switch (detail) {
        case 'Allergen is still assigned to a product':
            return 'Dieses Allergen ist noch einem Produkt zugeordnet.';
        case 'An allergen with this name already exists':
            return 'Ein Allergen mit diesem Namen existiert bereits.';
        default:
            return fallback;
    }
}
