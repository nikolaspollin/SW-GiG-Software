import { Component, computed, ElementRef, input, output, viewChild } from '@angular/core';
import {
    AMENDMENT_STATUS_LABELS,
    formatDateRange,
    formatReportFilters,
    type ReportDetail,
    type ReportFilter,
} from './report-api';

/** Shows the criteria and the calculated KPIs of a selected report. */
@Component({
    selector: 'app-report-detail',
    templateUrl: './report-detail.html',
    styleUrls: ['./report-detail.css'],
})
export class ReportDetailPanel {
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    readonly detail = input.required<ReportDetail>();
    readonly closed = output<void>();
    readonly sendRequested = output<void>();

    readonly statusLabels = AMENDMENT_STATUS_LABELS;
    readonly range = computed(() => formatDateRange(this.detail().report));
    readonly hasAnyData = computed(() => {
        const metrics = this.detail().metrics;
        return metrics.orderCount > 0 || metrics.amendmentCount > 0;
    });

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    formatFilters(filters: ReportFilter[]): string {
        return formatReportFilters(filters);
    }

    formatShare(share: number | null): string {
        return share === null ? 'Keine Daten' : `${Math.round(share * 100)} %`;
    }

    formatDuration(seconds: number | null): string {
        if (seconds === null) return 'Keine Daten';
        const formatted = new Intl.NumberFormat('de-DE', {
            minimumFractionDigits: 1,
            maximumFractionDigits: 1,
        }).format(seconds);
        return `${formatted} s`;
    }
}
