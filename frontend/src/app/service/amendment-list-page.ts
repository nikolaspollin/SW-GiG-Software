import { DatePipe } from '@angular/common';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { Pagination } from '../shared/management/pagination';
import { Amendment, AmendmentApi, amendmentErrorMessage, AmendmentFilters } from './amendment-api';
import { AmendmentSummary } from './amendment-summary';
import { Page } from './service-draft-api';

/** Service staff search the amendments of all tables here. They are changed on the page of the table. */
@Component({
    selector: 'app-amendment-list-page',
    imports: [Pagination, AmendmentSummary, DatePipe, FormField, RouterLink],
    templateUrl: './amendment-list-page.html',
    styleUrl: '../shared/styles/management-page.css',
})
export class AmendmentListPage implements OnInit {
    private readonly api = inject(AmendmentApi);
    private readonly destroyRef = inject(DestroyRef);

    readonly amendments = signal<Page<Amendment> | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly filters = signal<AmendmentFilters>({
        tableName: '',
        status: '',
        date: '',
        sort: 'createdAt,desc',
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
        this.busy.set(true);
        this.error.set('');
        this.api
            .search(this.appliedFilters, page)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.busy.set(false)),
            )
            .subscribe({
                next: (result) => this.amendments.set(result),
                error: (error: unknown) => {
                    this.amendments.set(null);
                    this.error.set(
                        amendmentErrorMessage(
                            error,
                            'Die Korrekturen konnten nicht geladen werden.',
                        ),
                    );
                },
            });
    }
}
