import { DatePipe } from '@angular/common';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { finalize, interval } from 'rxjs';
import { preparationErrorMessage } from './preparation-api';
import { Shortage, TicketApi } from './ticket-api';

@Component({
    selector: 'app-shortage-inbox',
    imports: [DatePipe, FormField],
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
    private readonly destroyRef = inject(DestroyRef);
    readonly busy = signal(false);
    readonly showFilters = signal(false);
    readonly error = signal('');
    readonly message = signal('');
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

    constructor() {
        interval(2000)
            .pipe(takeUntilDestroyed())
            .subscribe(() => this.results.reload());
    }

    toggleFilters() {
        this.showFilters.update((open) => !open);
        if (!this.showFilters()) {
            this.fields().reset(this.defaults);
            this.search();
        }
    }

    search(page = 0) {
        this.error.set('');
        this.message.set('');
        this.query.set({ ...this.filters(), page });
    }

    decide(report: Shortage, quantities?: HTMLFormElement) {
        if (this.busy()) return;
        const remaining: Record<string, number> = {};
        if (quantities) {
            new FormData(quantities).forEach((value, id) => (remaining[id] = Number(value)));
        }
        this.busy.set(true);
        this.error.set('');
        this.message.set('');
        this.api
            .decide(report, remaining)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.busy.set(false)),
            )
            .subscribe({
                next: () => {
                    this.query.update((query) => ({ ...query, page: 0 }));
                    this.message.set(
                        quantities ? 'Bestellung korrigiert.' : 'Auftrag wird fortgesetzt.',
                    );
                },
                error: (error) =>
                    this.error.set(preparationErrorMessage(error, 'Entscheidung fehlgeschlagen.')),
            });
    }
}
