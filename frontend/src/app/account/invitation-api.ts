import { HttpClient } from '@angular/common/http';
import { inject, Service } from '@angular/core';

export interface Invitation {
    name: string;
    email: string;
}

/** Calls the invitation API, which works without a login. */
@Service()
export class InvitationApi {
    private readonly http = inject(HttpClient);

    // The token goes into the body, because URLs end up in access logs.
    lookup(token: string) {
        return this.http.post<Invitation>('/api/invitations/lookup', { token });
    }

    accept(token: string, password: string) {
        return this.http.post<void>('/api/invitations/acceptance', { token, password });
    }
}
