import {
    afterNextRender,
    Component,
    DestroyRef,
    ElementRef,
    inject,
    Injector,
    signal,
    viewChild,
    type OnInit,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { firstValueFrom, type Observable } from 'rxjs';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import {
    REPORT_SORTS,
    ReportApi,
    formatDateRange,
    formatReportFilters,
    reportErrorMessage,
    type ReportDetail,
    type ReportFields,
    type ReportPage as ReportResultPage,
    type ReportSearch,
    type ReportSummary,
} from './report-api';
import { ReportDetailPanel } from './report-detail';
import { ReportEditor } from './report-editor';
import { ReportSendDialog } from './report-send-dialog';
import { ReportSummaries } from './report-summaries';

const EMPTY_SEARCH: ReportSearch = { name: '', sort: 'createdAt,desc' };

/** Manager page to search, create, view, edit, delete and send saved operational reports. */
@Component({
    selector: 'app-report-page',
    imports: [FormField, ReportEditor, ReportDetailPanel, ReportSendDialog, ReportSummaries, DeleteDialog],
    templateUrl: './report-page.html',
    styleUrls: ['../shared/styles/management-page.css', './report-page.css'],
})
export class ReportPage implements OnInit {
    private readonly api = inject(ReportApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly reportEditor = viewChild(ReportEditor);
    private readonly reportDetail = viewChild(ReportDetailPanel);
    private readonly newReportButton =
        viewChild.required<ElementRef<HTMLButtonElement>>('newReportButton');
    // Paging keeps the last submitted search, not what is typed but not yet searched.
    private appliedSearch = EMPTY_SEARCH;
    private panelTrigger: HTMLElement | null = null;

    readonly sorts = REPORT_SORTS;
    readonly results = signal<ReportResultPage | null>(null);
    readonly detail = signal<ReportDetail | null>(null);
    readonly editor = signal<{ report: ReportSummary | null } | null>(null);
    readonly pendingDelete = signal<ReportSummary | null>(null);
    readonly sendTarget = signal<ReportSummary | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly deleteError = signal('');
    readonly sendError = signal('');
    readonly message = signal('');

    readonly search = signal<ReportSearch>(EMPTY_SEARCH);
    readonly searchForm = form(this.search, (path) => {
        maxLength(path.name, 120);
    });

    readonly formatRange = formatDateRange;
    readonly formatFilters = formatReportFilters;

    ngOnInit() {
        void this.load();
    }

    submitSearch(event: Event) {
        event.preventDefault();
        if (this.searchForm().valid()) void this.load(0, this.search());
    }

    async load(page = 0, search = this.appliedSearch) {
        await this.run(
            this.api.list(search, page),
            (results) => {
                this.appliedSearch = search;
                this.results.set(results);
            },
            'Die Auswertungen konnten nicht geladen werden.',
        );
    }

    async show(id: string, event: Event) {
        const trigger = event.currentTarget as HTMLElement;
        await this.run(
            this.api.get(id),
            (detail) => {
                this.editor.set(null);
                this.panelTrigger = trigger;
                this.detail.set(detail);
                afterNextRender(() => this.reportDetail()?.focusHeading(), {
                    injector: this.injector,
                });
            },
            'Die Auswertung konnte nicht geladen werden.',
        );
    }

    closeDetail() {
        this.detail.set(null);
        this.error.set('');
        this.restoreFocus(this.panelTrigger);
    }

    newReport(event: Event) {
        this.openEditor(null, event.currentTarget as HTMLElement);
    }

    async editReport(id: string, event: Event) {
        const trigger = event.currentTarget as HTMLElement;
        // Reload the report so the form never starts from a stale list entry.
        await this.run(
            this.api.get(id),
            (detail) => this.openEditor(detail.report, trigger),
            'Die Auswertung konnte nicht geladen werden.',
        );
    }

    closeEditor() {
        this.editor.set(null);
        this.error.set('');
        this.restoreFocus(this.panelTrigger);
    }

    async create(fields: ReportFields) {
        await this.saveWith(this.api.create(fields));
    }

    async update(fields: ReportFields) {
        const report = this.editor()?.report;
        if (report) await this.saveWith(this.api.update(report, fields));
    }

    requestDelete(report: ReportSummary) {
        if (this.busy()) return;
        this.deleteError.set('');
        this.pendingDelete.set(report);
    }

    openSend() {
        const report = this.detail()?.report;
        if (!report || this.busy()) return;
        this.sendError.set('');
        this.sendTarget.set(report);
    }

    cancelSend() {
        if (this.busy()) return;
        this.sendTarget.set(null);
        this.sendError.set('');
    }

    async sendReport(recipient: string) {
        const report = this.sendTarget();
        if (!report) return;
        const done = await this.run(
            this.api.send(report, recipient),
            () => this.sendTarget.set(null),
            'Die E-Mail konnte nicht gesendet werden.',
            this.sendError,
        );
        if (done && !this.destroyRef.destroyed) {
            this.message.set(`Auswertung an ${recipient} gesendet.`);
        }
    }

    cancelDelete() {
        if (this.busy()) return;
        this.pendingDelete.set(null);
        this.deleteError.set('');
    }

    async confirmDelete() {
        const report = this.pendingDelete();
        if (!report) return;

        const done = await this.run(
            this.api.delete(report.id),
            () => this.pendingDelete.set(null),
            'Die Auswertung konnte nicht gelöscht werden.',
            this.deleteError,
        );
        if (done) {
            if (this.detail()?.report.id === report.id) this.detail.set(null);
            await this.load(this.results()?.page.number ?? 0);
            if (!this.destroyRef.destroyed) {
                this.message.set(`„${report.name}“ wurde gelöscht.`);
                this.restoreFocus(null);
            }
        }
    }

    private async saveWith(request: Observable<ReportSummary>) {
        const saved = await this.run(
            request,
            () => this.editor.set(null),
            'Die Auswertung konnte nicht gespeichert werden.',
        );
        if (saved) {
            await this.load(this.results()?.page.number ?? 0);
            if (!this.destroyRef.destroyed) {
                this.message.set('Auswertung gespeichert.');
                this.restoreFocus(this.panelTrigger);
            }
        }
    }

    private openEditor(report: ReportSummary | null, trigger: HTMLElement) {
        this.panelTrigger = trigger;
        this.detail.set(null);
        this.message.set('');
        this.error.set('');
        this.editor.set({ report });
        afterNextRender(() => this.reportEditor()?.focusHeading(), { injector: this.injector });
    }

    private restoreFocus(trigger: HTMLElement | null) {
        afterNextRender(
            () => {
                if (trigger?.isConnected && !trigger.matches(':disabled')) trigger.focus();
                else this.newReportButton().nativeElement.focus();
            },
            { injector: this.injector },
        );
    }

    private async run<T>(
        request: Observable<T>,
        apply: (result: T) => void,
        fallback: string,
        target = this.error,
    ) {
        if (this.busy()) return false;
        this.busy.set(true);
        target.set('');
        this.message.set('');
        try {
            const result = await firstValueFrom(request.pipe(takeUntilDestroyed(this.destroyRef)));
            if (this.destroyRef.destroyed) return false;
            apply(result);
            return true;
        } catch (error: unknown) {
            if (!this.destroyRef.destroyed) target.set(reportErrorMessage(error, fallback));
            return false;
        } finally {
            if (!this.destroyRef.destroyed) this.busy.set(false);
        }
    }
}
