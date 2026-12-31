import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';
import { onDay, Page } from './service-draft-api';

export type ClarificationStatus = 'DRAFT' | 'SENT' | 'ANSWERED' | 'CONFIRMED';

export const CLARIFICATION_STATUS: Record<ClarificationStatus, string> = {
    DRAFT: 'Entwurf',
    SENT: 'Gesendet',
    ANSWERED: 'Beantwortet',
    CONFIRMED: 'Bestätigt',
};

/** A question to the guest about the note of one ordered item. */
export interface Clarification {
    id: string;
    version: number;
    sessionId: string;
    tableName: string;
    itemId: string;
    productName: string;
    note: string;
    question: string;
    status: ClarificationStatus;
    author: string;
    createdAt: string;
    // null for drafts
    sentBy: string | null;
    sentAt: string | null;
    // null until a guest replies
    reply: string | null;
    repliedAt: string | null;
    // null until staff confirm the reply
    confirmedBy: string | null;
    confirmedAt: string | null;
}

export interface ClarificationInput {
    itemId: string;
    question: string;
}

export interface ClarificationFilters {
    tableName: string;
    status: ClarificationStatus | '';
    // Day of creation as yyyy-MM-dd, empty for all days
    date: string;
    sort: 'createdAt,desc' | 'createdAt,asc';
}

@Service()
export class ClarificationApi {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/service';

    search({ tableName, status, date, sort }: ClarificationFilters, page: number) {
        let params = new HttpParams({ fromObject: { page, sort, tableName: tableName.trim() } });
        if (status) params = params.set('status', status);
        return this.http.get<Page<Clarification>>(`${this.root}/clarifications`, {
            params: onDay(params, date),
        });
    }

    // Asks the AI for a question. Nothing is saved.
    suggest(orderId: string, itemId: string) {
        return this.http.post<{ question: string }>(
            `${this.root}/orders/${orderId}/clarifications/suggestion`,
            { itemId },
        );
    }

    suggestForDraft(id: string) {
        return this.http.post<{ question: string }>(
            `${this.root}/clarifications/${id}/suggestion`,
            null,
        );
    }

    create(orderId: string, input: ClarificationInput) {
        return this.http.post<Clarification>(
            `${this.root}/orders/${orderId}/clarifications`,
            input,
        );
    }

    edit({ id, version }: Clarification, question: string) {
        return this.http.put<Clarification>(`${this.root}/clarifications/${id}`, {
            version,
            question,
        });
    }

    send({ id, version }: Clarification) {
        return this.http.post<Clarification>(`${this.root}/clarifications/${id}/send`, { version });
    }

    // Afterwards the guest can no longer edit the reply.
    confirm({ id, version }: Clarification) {
        return this.http.post<Clarification>(`${this.root}/clarifications/${id}/confirmation`, {
            version,
        });
    }

    delete({ id, version }: Clarification) {
        return this.http.delete<void>(`${this.root}/clarifications/${id}`, { params: { version } });
    }
}
