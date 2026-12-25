import { Component, ElementRef, input, linkedSignal, output, viewChild } from '@angular/core';
import { form, FormField, maxLength, required, validate } from '@angular/forms/signals';
import { reportFilter, type ReportFields, type ReportSource, type ReportSummary } from './report-api';

interface ReportFormValues {
    name: string;
    fromDate: string;
    untilDate: string;
    tableName: string;
    source: '' | ReportSource;
}

function toFormValues(report: ReportSummary | null): ReportFormValues {
    return {
        name: report?.name ?? '',
        fromDate: report?.fromDate ?? '',
        untilDate: report?.untilDate ?? '',
        tableName: report ? reportFilter(report, 'TABLE') : '',
        source: report ? (reportFilter(report, 'SOURCE') as '' | ReportSource) : '',
    };
}

/** Form to create a report or to edit name, date range and filters of a saved one. */
@Component({
    selector: 'app-report-editor',
    imports: [FormField],
    templateUrl: './report-editor.html',
    styleUrls: ['../shared/styles/management-editor.css', './report-editor.css'],
})
export class ReportEditor {
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    readonly initial = input<ReportSummary | null>(null);
    readonly busy = input(false);
    readonly serverError = input('');
    readonly created = output<ReportFields>();
    readonly updated = output<ReportFields>();
    readonly cancelled = output<void>();

    readonly values = linkedSignal(() => toFormValues(this.initial()));
    readonly reportForm = form(this.values, (path) => {
        required(path.name);
        maxLength(path.name, 120);
        validate(path.name, ({ value }) => (value().trim() ? null : { kind: 'blank' }));
        required(path.fromDate);
        required(path.untilDate);
        maxLength(path.tableName, 120);
        validate(path.untilDate, ({ value, valueOf }) =>
            value() && valueOf(path.fromDate) && value() < valueOf(path.fromDate)
                ? { kind: 'range' }
                : null,
        );
    });

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    save(event: Event) {
        event.preventDefault();
        if (this.busy() || this.reportForm().invalid()) return;

        const values = this.values();
        const fields: ReportFields = {
            name: values.name.trim(),
            fromDate: values.fromDate,
            untilDate: values.untilDate,
            tableName: values.tableName.trim(),
            source: values.source,
        };
        if (this.initial()) this.updated.emit(fields);
        else this.created.emit(fields);
    }
}
