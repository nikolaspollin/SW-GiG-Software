import { DatePipe } from '@angular/common';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { Pagination } from '../shared/management/pagination';
import { amendmentErrorMessage } from './amendment-api';
import { Clarification, ClarificationApi, ClarificationFilters } from './clarification-api';
import { ClarificationSummary } from './clarification-summary';
import { Page } from './service-draft-api';

/** Service staff search the clarifications of all tables here. They are changed on the page of the table. */
@Component({
    selector: 'app-clarification-list-page',
    imports: [Pagination, ClarificationSummary, DatePipe, FormField, RouterLink],
    templateUrl: './clarification-list-page.html',
    styleUrl: '../shared/styles/management-page.css',
})
export class ClarificationListPage implements OnInit {
    private readonly api = inject(ClarificationApi);
    private readonly destroyRef = inject(DestroyRef);

    readonly clarifications = signal<Page<Clarification> | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly filters = signal<ClarificationFilters>({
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
                next: (result) => this.clarifications.set(result),
                error: (error: unknown) => {
                    this.clarifications.set(null);
                    this.error.set(
                        amendmentErrorMessage(
                            error,
                            'Die Rückfragen konnten nicht geladen werden.',
                        ),
                    );
                },
            });
    }
}
