import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import type { GuestMenuResponse } from './guest-menu-models';

@Service()
export class GuestMenuApi {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/guest/menu';

    getPage(page: number, expectedMenuId?: string, excludedAllergenIds: readonly string[] = []) {
        let params = new HttpParams().set('page', page);

        if (expectedMenuId) params = params.set('expectedMenuId', expectedMenuId);
        params = params.appendAll({ excludedAllergenIds });

        return this.http.get<GuestMenuResponse>(this.root, { params });
    }
}
