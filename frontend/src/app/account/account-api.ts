import { HttpClient } from '@angular/common/http';
import { inject, Service } from '@angular/core';

/** Changes name and password of the signed-in person. */
@Service()
export class AccountApi {
    private readonly http = inject(HttpClient);

    changeName(name: string) {
        return this.http.put<void>('/api/account/name', { name });
    }

    changePassword(currentPassword: string, newPassword: string) {
        return this.http.put<void>('/api/account/password', { currentPassword, newPassword });
    }
}
