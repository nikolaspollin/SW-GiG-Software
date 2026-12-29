import {
    afterNextRender,
    Component,
    computed,
    DestroyRef,
    effect,
    ElementRef,
    inject,
    Injector,
    input,
    signal,
    untracked,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { firstValueFrom, type Observable } from 'rxjs';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import {
    ReportApi,
    formatReportDate,
    formatReportFilters,
    reportErrorMessage,
    type ReportAiSummary,
    type ReportSnapshot,
    type ReportSummaryPage,
    type SummarySearch,
} from './report-api';

const EMPTY_SEARCH: SummarySearch = { query: '', status: '' };

/** Lets a manager create, edit, search, approve and delete AI summaries of a report. */
@Component({
    selector: 'app-report-summaries',
    imports: [FormField, DeleteDialog],
    templateUrl: './report-summaries.html',
    styleUrls: ['./report-summaries.css'],
})
export class ReportSummaries {
    readonly reportId = input.required<string>();

    private readonly api = inject(ReportApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly element = inject(ElementRef) as ElementRef<HTMLElement>;
    private readonly editField = viewChild<ElementRef<HTMLTextAreaElement>>('summaryEdit');
    private appliedSearch: SummarySearch = EMPTY_SEARCH;
    private reportRevision = 0;

    readonly summaries = signal<ReportSummaryPage | null>(null);
    readonly busy = signal(false);
    readonly busyLabel = signal('Bitte warten …');
    readonly error = signal('');
    readonly message = signal('');
    readonly editingId = signal<string | null>(null);
    readonly editingText = signal('');
    readonly editTouched = signal(false);
    readonly editError = signal('');
    readonly pendingDelete = signal<ReportAiSummary | null>(null);
    readonly deleteError = signal('');

    readonly search = signal<SummarySearch>(EMPTY_SEARCH);
    readonly searchForm = form(this.search, (path) => {
        maxLength(path.query, 120);
    });
    readonly editInvalid = computed(() => {
        const text = this.editingText().trim();
        return text.length === 0 || text.length > 4000;
    });
    readonly deleteDescription = computed(() => {
        const summary = this.pendingDelete();
        return summary
            ? `„Zusammenfassung vom ${this.formatTimestamp(summary.createdAt)}“ wird dauerhaft gelöscht.`
            : '';
    });

    readonly formatFilters = formatReportFilters;

    constructor() {
        effect(() => {
            this.reportId();
            untracked(() => this.startReport());
        });
    }

    async load(page = 0, search = this.appliedSearch): Promise<boolean> {
        const reportId = this.reportId();
        const done = await this.run(
            this.api.listSummaries(reportId, search, page),
            (result) => {
                this.appliedSearch = search;
                this.summaries.set(result);
            },
            'Die Zusammenfassungen konnten nicht geladen werden.',
        );
        if (done && page > 0 && this.summaries()?.content.length === 0) {
            return this.load(page - 1, search);
        }
        return done;
    }

    submitSearch(event: Event) {
        event.preventDefault();
        if (this.searchForm().valid()) void this.load(0, this.search());
    }

    async generate() {
        const done = await this.run(
            this.api.generateSummary(this.reportId()),
            () => undefined,
            'Die KI-Zusammenfassung konnte nicht erstellt werden.',
            'Zusammenfassung wird erstellt …',
        );
        if (!done) return;
        this.search.set(EMPTY_SEARCH);
        if (await this.load(0, EMPTY_SEARCH)) {
            this.message.set('KI-Zusammenfassung erstellt.');
            this.focusHeading();
        }
    }

    startEdit(summary: ReportAiSummary) {
        if (this.busy()) return;
        this.error.set('');
        this.message.set('');
        this.editError.set('');
        this.editTouched.set(false);
        this.editingId.set(summary.id);
        this.editingText.set(summary.text);
        afterNextRender(() => this.editField()?.nativeElement.focus(), { injector: this.injector });
    }

    cancelEdit() {
        if (this.busy()) return;
        this.editingId.set(null);
        this.editingText.set('');
        this.editError.set('');
        this.focusHeading();
    }

    onEditInput(event: Event) {
        this.setEditText((event.target as HTMLTextAreaElement).value);
    }

    setEditText(value: string) {
        this.editingText.set(value);
        this.editTouched.set(true);
    }

    async saveEdit(summary: ReportAiSummary) {
        if (this.editInvalid() || this.busy()) {
            this.editTouched.set(true);
            return;
        }
        const done = await this.run(
            this.api.updateSummary(summary, this.editingText()),
            () => {
                this.editingId.set(null);
                this.editingText.set('');
            },
            'Die Zusammenfassung konnte nicht gespeichert werden.',
            'Bitte warten …',
            this.editError,
        );
        if (!done) return;
        if (await this.load(this.summaries()?.page.number ?? 0)) {
            this.message.set('Zusammenfassung gespeichert.');
            this.focusHeading();
        }
    }

    async approve(summary: ReportAiSummary) {
        const done = await this.run(
            this.api.approveSummary(summary),
            () => undefined,
            'Die Zusammenfassung konnte nicht freigegeben werden.',
            'Bitte warten …',
        );
        if (!done) return;
        if (await this.load(this.summaries()?.page.number ?? 0)) {
            this.message.set('Zusammenfassung freigegeben.');
            this.focusHeading();
        }
    }

    requestDelete(summary: ReportAiSummary) {
        if (this.busy()) return;
        this.deleteError.set('');
        this.pendingDelete.set(summary);
    }

    cancelDelete() {
        if (this.busy()) return;
        this.pendingDelete.set(null);
        this.deleteError.set('');
    }

    async confirmDelete() {
        const summary = this.pendingDelete();
        if (!summary) return;
        const done = await this.run(
            this.api.deleteSummary(summary),
            () => this.pendingDelete.set(null),
            'Die Zusammenfassung konnte nicht gelöscht werden.',
            'Wird gelöscht …',
            this.deleteError,
        );
        if (!done) return;
        if (await this.load(this.summaries()?.page.number ?? 0)) {
            this.message.set('Zusammenfassung gelöscht.');
            this.focusHeading();
        }
    }

    formatTimestamp(value: string): string {
        return new Intl.DateTimeFormat('de-DE', { dateStyle: 'medium', timeStyle: 'short' }).format(
            new Date(value),
        );
    }

    formatRange(snapshot: ReportSnapshot): string {
        const from = formatReportDate(snapshot.fromDate);
        const until = formatReportDate(snapshot.untilDate);
        return from === until ? from : `${from} – ${until}`;
    }

    private startReport() {
        this.reportRevision++;
        this.busy.set(false);
        this.editingId.set(null);
        this.editingText.set('');
        this.pendingDelete.set(null);
        this.error.set('');
        this.message.set('');
        this.deleteError.set('');
        this.editError.set('');
        this.search.set(EMPTY_SEARCH);
        this.appliedSearch = EMPTY_SEARCH;
        this.summaries.set(null);
        void this.load(0, EMPTY_SEARCH);
    }

    private focusHeading() {
        afterNextRender(
            () =>
                this.element.nativeElement
                    .querySelector<HTMLElement>('#report-summaries-title')
                    ?.focus(),
            { injector: this.injector },
        );
    }

    private async run<T>(
        request: Observable<T>,
        apply: (result: T) => void,
        fallback: string,
        label = 'Bitte warten …',
        target = this.error,
    ) {
        if (this.busy()) return false;
        const revision = this.reportRevision;
        const isCurrent = () => revision === this.reportRevision && !this.destroyRef.destroyed;
        this.busyLabel.set(label);
        this.busy.set(true);
        target.set('');
        this.message.set('');
        try {
            const result = await firstValueFrom(request.pipe(takeUntilDestroyed(this.destroyRef)));
            if (!isCurrent()) return false;
            apply(result);
            return true;
        } catch (error: unknown) {
            if (isCurrent()) target.set(reportErrorMessage(error, fallback));
            return false;
        } finally {
            if (isCurrent()) this.busy.set(false);
        }
    }
}
