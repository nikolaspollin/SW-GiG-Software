import { DatePipe } from '@angular/common';
import { Component, inject, input, output, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { Pagination } from '../shared/management/pagination';
import { Shortage, TicketApi } from './ticket-api';

@Component({
    selector: 'app-shortage-inbox',
    imports: [Pagination, DatePipe, FormField],
    templateUrl: './shortage-inbox.html',
    styleUrls: ['../shared/styles/management-page.css', './preparation-tickets-page.css'],
    styles: `
        .decision {
            display: grid;
            gap: 0.75rem;
            margin-top: 0.75rem;
        }
        .decision label {
            display: flex;
            align-items: center;
            flex-wrap: wrap;
            gap: 0.5rem;
        }
        .decision strong {
            flex-basis: 100%;
        }
    `,
})
export class ShortageInbox {
    private readonly api = inject(TicketApi);
    readonly disabled = input.required<boolean>();
    readonly decided = output<{ report: Shortage; remaining: Record<string, number> }>();
    readonly showFilters = signal(false);
    readonly labels = {
        OPEN: 'Offen',
        RESUMED: 'Fortgesetzt',
        CORRECTED: 'Korrigiert',
        WITHDRAWN: 'Zurückgezogen',
    };
    readonly statuses = Object.keys(this.labels) as Shortage['status'][];
    private readonly defaults = { tableName: '', status: 'OPEN', sort: 'ASC' };
    readonly filters = signal(this.defaults);
    readonly fields = form(this.filters, (path) => maxLength(path.tableName, 120));
    private readonly query = signal({ ...this.filters(), page: 0 });
    readonly results = rxResource({
        params: this.query,
        stream: ({ params }) => this.api.shortages(params),
    });

    toggleFilters() {
        this.showFilters.update((open) => !open);
        if (!this.showFilters()) {
            this.fields().reset(this.defaults);
            this.search();
        }
    }

    search() {
        this.query.set({ ...this.filters(), page: 0 });
    }

    move(page: number) {
        this.query.update((query) => ({ ...query, page }));
    }

    decide(report: Shortage, quantities?: HTMLFormElement) {
        const remaining: Record<string, number> = {};
        if (quantities) {
            new FormData(quantities).forEach((value, id) => (remaining[id] = Number(value)));
        }
        this.decided.emit({ report, remaining });
    }
}
