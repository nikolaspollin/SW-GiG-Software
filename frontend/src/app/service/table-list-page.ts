import { DatePipe } from '@angular/common';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { RouterLink } from '@angular/router';
import { finalize, of, switchMap } from 'rxjs';
import { Pagination } from '../shared/management/pagination';
import {
    Page,
    ServiceDraftApi,
    serviceErrorMessage,
    TableFilters,
    TableSummary,
} from './service-draft-api';

/** Service staff pick an open table here to take its order. */
@Component({
    selector: 'app-table-list-page',
    imports: [Pagination, DatePipe, FormField, RouterLink],
    templateUrl: './table-list-page.html',
    styleUrls: ['../shared/styles/management-page.css', './table-list-page.css'],
})
export class TableListPage implements OnInit {
    private readonly api = inject(ServiceDraftApi);
    private readonly destroyRef = inject(DestroyRef);

    readonly tables = signal<Page<TableSummary> | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly filters = signal<TableFilters>({
        tableName: '',
        date: '',
        withDraft: false,
        sort: 'tableName,asc',
    });
    readonly filterForm = form(this.filters, (path) => maxLength(path.tableName, 120));
    // Paging keeps the filters of the last search while the form is being edited.
    private appliedFilters = this.filters();

    ngOnInit() {
        this.load(0);
    }

    search(event: Event) {
        event.preventDefault();
        if (this.busy() || this.filterForm().invalid()) return;
        this.appliedFilters = this.filters();
        this.load(0);
    }

    load(page: number) {
        if (this.busy()) return;
        const filters = this.appliedFilters;
        this.busy.set(true);
        this.error.set('');
        this.api
            .listTables(filters, page)
            .pipe(
                // Tables may have closed since, so the requested page can be gone.
                switchMap((result) =>
                    page > 0 && page >= result.page.totalPages
                        ? this.api.listTables(filters, 0)
                        : of(result),
                ),
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.busy.set(false)),
            )
            .subscribe({
                next: (result) => this.tables.set(result),
                error: (error: unknown) => {
                    this.tables.set(null);
                    this.error.set(
                        serviceErrorMessage(error, 'Die Tische konnten nicht geladen werden.'),
                    );
                },
            });
    }
}
