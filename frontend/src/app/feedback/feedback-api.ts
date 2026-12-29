import { HttpClient } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import { withGuestToken } from '../shared/guest-access';

export interface Feedback {
    id: string;
    rating: number;
    text: string | null;
    createdAt: string;
    updatedAt: string;
}

export interface FeedbackInput {
    rating: number;
    text: string | null;
}

@Service()
export class FeedbackApi {
    private readonly http = inject(HttpClient);
    private readonly baseUrl = '/api/feedback';

    list(token: string) {
        return this.http.get<Feedback[]>(`${this.baseUrl}/current`, withGuestToken(token));
    }

    create(token: string, input: FeedbackInput) {
        return this.http.post<Feedback>(this.baseUrl, input, withGuestToken(token));
    }

    update(token: string, id: string, input: FeedbackInput) {
        return this.http.put<Feedback>(
            `${this.baseUrl}/${encodeURIComponent(id)}`,
            input,
            withGuestToken(token),
        );
    }

    remove(token: string, id: string) {
        return this.http.delete<void>(
            `${this.baseUrl}/${encodeURIComponent(id)}`,
            withGuestToken(token),
        );
    }
}
