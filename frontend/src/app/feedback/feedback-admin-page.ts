import {
    afterNextRender,
    Component,
    computed,
    DestroyRef,
    ElementRef,
    inject,
    Injector,
    OnInit,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { DatePipe } from '@angular/common';
import { firstValueFrom, Observable } from 'rxjs';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import type { Page } from '../service/service-draft-api';
import {
    Assignee,
    FeedbackAdminApi,
    feedbackErrorMessage,
    FeedbackFilters,
    FOLLOW_UP_STATUS,
    FollowUp,
    FollowUpInput,
    ManagedFeedback,
} from './feedback-admin-api';
import { FeedbackFollowUpEditor } from './feedback-follow-up-editor';

const EMPTY_FILTERS: FeedbackFilters = {
    tableName: '',
    rating: '',
    from: '',
    until: '',
    sort: 'createdAt,desc',
};

/** Manager page to search guest feedback and manage follow-up actions. */
@Component({
    selector: 'app-feedback-admin-page',
    imports: [DatePipe, DeleteDialog, FeedbackFollowUpEditor, FormField],
    templateUrl: './feedback-admin-page.html',
    styleUrls: [
        '../shared/styles/management-page.css',
        './feedback-status.css',
        './feedback-admin-page.css',
    ],
})
export class FeedbackAdminPage implements OnInit {
    private readonly api = inject(FeedbackAdminApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly followUpEditor = viewChild(FeedbackFollowUpEditor);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    // Paging keeps the filters of the last search while the form is being edited.
    private appliedFilters = EMPTY_FILTERS;
    private editorTrigger: HTMLElement | null = null;

    readonly statusLabels = FOLLOW_UP_STATUS;
    readonly results = signal<Page<ManagedFeedback> | null>(null);
    readonly editor = signal<{ feedback: ManagedFeedback; followUp: FollowUp | null } | null>(null);
    readonly assignees = signal<Assignee[]>([]);
    readonly pendingCancel = signal<FollowUp | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly message = signal('');
    readonly cancelError = signal('');

    readonly filters = signal<FeedbackFilters>(EMPTY_FILTERS);
    readonly filterForm = form(this.filters, (path) => maxLength(path.tableName, 120));
    readonly dateRangeInvalid = computed(() => {
        const filters = this.filters();
        return !!filters.from && !!filters.until && filters.from > filters.until;
    });
    readonly cancelDescription = computed(
        () =>
            '„' +
            (this.pendingCancel()?.note ?? '') +
            '“ wird storniert und bleibt für die Nachvollziehbarkeit beim Feedback erhalten.',
    );

    ngOnInit() {
        void this.load(0);
    }

    search(event: Event) {
        event.preventDefault();
        if (this.busy() || this.filterForm().invalid() || this.dateRangeInvalid()) return;
        void this.load(0, this.filters());
    }

    refresh() {
        if (this.busy() || this.editor()) return;
        void this.load(this.results()?.page.number ?? 0);
    }

    async load(page = 0, filters = this.appliedFilters): Promise<boolean> {
        return this.run(
            this.api.searchFeedback(filters, page),
            (result) => {
                this.appliedFilters = filters;
                this.results.set(result);
            },
            'Das Feedback konnte nicht geladen werden.',
        );
    }

    newFollowUp(feedback: ManagedFeedback, event: Event) {
        void this.openEditor(feedback, null, event.currentTarget as HTMLElement);
    }

    editFollowUp(feedback: ManagedFeedback, followUp: FollowUp, event: Event) {
        if (followUp.status === 'CANCELLED') return;
        void this.openEditor(feedback, followUp, event.currentTarget as HTMLElement);
    }

    closeEditor() {
        if (this.busy()) return;
        this.editor.set(null);
        this.error.set('');
        this.restoreFocus(this.editorTrigger);
    }

    async save(input: FollowUpInput) {
        const current = this.editor();
        if (!current || this.busy()) return;
        const request = current.followUp
            ? this.api.editFollowUp(current.followUp, input)
            : this.api.createFollowUp(current.feedback.id, input);
        const saved = await this.run(request, () => {}, 'Die Maßnahme konnte nicht gespeichert werden.');
        if (!saved) return;
        this.editor.set(null);
        const loaded = await this.load(this.results()?.page.number ?? 0);
        if (loaded && !this.destroyRef.destroyed) {
            this.message.set(current.followUp ? 'Maßnahme gespeichert.' : 'Maßnahme angelegt.');
            this.restoreFocus(this.editorTrigger);
        }
    }

    requestCancel(followUp: FollowUp) {
        if (this.busy() || followUp.status === 'CANCELLED') return;
        this.cancelError.set('');
        this.pendingCancel.set(followUp);
    }

    cancelCancel() {
        if (this.busy()) return;
        this.pendingCancel.set(null);
        this.cancelError.set('');
    }

    async confirmCancel() {
        const followUp = this.pendingCancel();
        if (!followUp || this.busy()) return;
        const cancelled = await this.run(
            this.api.cancelFollowUp(followUp),
            () => this.pendingCancel.set(null),
            'Die Maßnahme konnte nicht storniert werden.',
            this.cancelError,
        );
        if (!cancelled) return;
        if (this.editor()?.followUp?.id === followUp.id) this.editor.set(null);
        const loaded = await this.load(this.results()?.page.number ?? 0);
        if (loaded && !this.destroyRef.destroyed) {
            this.message.set('Maßnahme storniert.');
            this.restoreFocus(null);
        }
    }

    formatDate(date: string) {
        const [year, month, day] = date.split('-');
        return `${day}.${month}.${year}`;
    }

    private async openEditor(
        feedback: ManagedFeedback,
        followUp: FollowUp | null,
        trigger: HTMLElement,
    ) {
        if (this.busy()) return;
        const loaded = await this.run(
            this.api.assignees(),
            (assignees) => this.assignees.set(assignees),
            'Die Servicekräfte konnten nicht geladen werden.',
        );
        if (!loaded) return;
        this.editorTrigger = trigger;
        this.message.set('');
        this.error.set('');
        this.editor.set({ feedback, followUp });
        afterNextRender(() => this.followUpEditor()?.focusHeading(), { injector: this.injector });
    }

    private restoreFocus(trigger: HTMLElement | null) {
        afterNextRender(
            () => {
                if (trigger?.isConnected && !trigger.matches(':disabled')) trigger.focus();
                else this.heading().nativeElement.focus();
            },
            { injector: this.injector },
        );
    }

    private async run<T>(
        request: Observable<T>,
        apply: (value: T) => void,
        fallback: string,
        target = this.error,
    ): Promise<boolean> {
        if (this.busy()) return false;
        this.busy.set(true);
        target.set('');
        this.message.set('');
        try {
            const value = await firstValueFrom(request.pipe(takeUntilDestroyed(this.destroyRef)));
            if (this.destroyRef.destroyed) return false;
            apply(value);
            return true;
        } catch (error: unknown) {
            if (!this.destroyRef.destroyed) target.set(feedbackErrorMessage(error, fallback));
            return false;
        } finally {
            if (!this.destroyRef.destroyed) this.busy.set(false);
        }
    }
}
