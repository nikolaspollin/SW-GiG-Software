import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField } from '@angular/forms/signals';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '../auth/auth-service';
import type { Page } from '../service/service-draft-api';
import {
    FeedbackAdminApi,
    feedbackErrorMessage,
    FOLLOW_UP_STATUS,
    FollowUp,
    FollowUpFilters,
    FollowUpStatus,
} from './feedback-admin-api';

const EMPTY_FILTERS: FollowUpFilters = { status: '' };

/** Service staff see the follow-ups assigned to them here. Managers see all follow-ups. */
@Component({
    selector: 'app-follow-ups-page',
    imports: [FormField],
    templateUrl: './follow-ups-page.html',
    styleUrls: [
        '../shared/styles/management-page.css',
        './feedback-status.css',
        './follow-ups-page.css',
    ],
})
export class FollowUpsPage implements OnInit {
    private readonly api = inject(FeedbackAdminApi);
    private readonly auth = inject(AuthService);
    private readonly destroyRef = inject(DestroyRef);

    readonly statusLabels = FOLLOW_UP_STATUS;
    readonly results = signal<Page<FollowUp> | null>(null);
    readonly filters = signal<FollowUpFilters>(EMPTY_FILTERS);
    readonly filterForm = form(this.filters);
    readonly busy = signal(false);
    readonly error = signal('');
    // Paging keeps the filters of the last search while the form is being edited.
    private appliedFilters = EMPTY_FILTERS;

    readonly isManager = computed(() => this.auth.hasAnyRole(['MANAGER']));
    readonly visibleStatuses = computed<FollowUpStatus[]>(() =>
        this.isManager() ? ['OPEN', 'IN_PROGRESS', 'DONE', 'CANCELLED'] : ['OPEN', 'IN_PROGRESS', 'DONE'],
    );
    readonly intro = computed(() =>
        this.isManager()
            ? 'Alle Maßnahmen aus dem Gästefeedback.'
            : 'Aufgaben aus dem Gästefeedback, die dir zugewiesen sind.',
    );

    ngOnInit() {
        void this.load(0);
    }

    search(event: Event) {
        event.preventDefault();
        if (this.busy()) return;
        void this.load(0, this.filters());
    }

    refresh() {
        if (this.busy()) return;
        void this.load(this.results()?.page.number ?? 0);
    }

    async load(page = 0, filters = this.appliedFilters) {
        if (this.busy()) return;
        this.busy.set(true);
        this.error.set('');
        try {
            const result = await firstValueFrom(
                this.api.searchFollowUps(filters, page).pipe(takeUntilDestroyed(this.destroyRef)),
            );
            if (this.destroyRef.destroyed) return;
            this.appliedFilters = filters;
            this.results.set(result);
        } catch (error: unknown) {
            if (!this.destroyRef.destroyed) {
                this.error.set(
                    feedbackErrorMessage(error, 'Die Maßnahmen konnten nicht geladen werden.'),
                );
            }
        } finally {
            if (!this.destroyRef.destroyed) this.busy.set(false);
        }
    }

    formatDate(date: string) {
        const [year, month, day] = date.split('-');
        return `${day}.${month}.${year}`;
    }
}
