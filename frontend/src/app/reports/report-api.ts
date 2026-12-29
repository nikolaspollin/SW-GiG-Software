import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Service } from '@angular/core';

export type ReportFilterField = 'TABLE' | 'SOURCE';
export type ReportSource = 'QR' | 'SERVICE';
export type ReportSort = 'createdAt,desc' | 'name,asc' | 'fromDate,desc';

export const REPORT_SORTS: { value: ReportSort; label: string }[] = [
    { value: 'createdAt,desc', label: 'Zuletzt erstellt' },
    { value: 'name,asc', label: 'Name (A–Z)' },
    { value: 'fromDate,desc', label: 'Zeitraum (neueste zuerst)' },
];

export const SOURCE_LABELS: Record<ReportSource, string> = {
    QR: 'QR-Code',
    SERVICE: 'Service',
};

export const AMENDMENT_STATUS_LABELS: Record<string, string> = {
    PENDING: 'Offen',
    APPLIED: 'Angewendet',
    REJECTED: 'Abgelehnt',
    CANCELLED: 'Storniert',
};

export interface ReportFilter {
    field: ReportFilterField;
    value: string;
}

// Fields of the editor; the API receives the table and source as filter criteria.
export interface ReportFields {
    name: string;
    fromDate: string;
    untilDate: string;
    tableName: string;
    source: '' | ReportSource;
}

export interface ReportSummary {
    id: string;
    version: number;
    name: string;
    fromDate: string;
    untilDate: string;
    filters: ReportFilter[];
    ownerName: string;
    createdAt: string;
    updatedAt: string;
}

export interface ExtraMetric {
    name: string;
    quantity: number;
    orders: number;
}

export interface AmendmentStatusMetric {
    status: string;
    count: number;
}

export interface ReportMetrics {
    orderCount: number;
    qrOrders: number;
    serviceOrders: number;
    qrShare: number | null;
    timedOrderCount: number;
    averageDraftToSubmissionSeconds: number | null;
    commonExtras: ExtraMetric[];
    amendmentCount: number;
    amendmentsByStatus: AmendmentStatusMetric[];
}

export interface ReportDetail {
    report: ReportSummary;
    metrics: ReportMetrics;
}

export interface ReportPage {
    content: ReportSummary[];
    page: { number: number; totalPages: number; totalElements: number };
}

export interface ReportSearch {
    name: string;
    sort: ReportSort;
}

export type SummaryStatus = 'DRAFT' | 'APPROVED';

export interface ReportSnapshot {
    id: string;
    reportVersion: number;
    fromDate: string;
    untilDate: string;
    filters: ReportFilter[];
    metrics: ReportMetrics;
    createdAt: string;
}

export interface ReportAiSummary {
    id: string;
    version: number;
    reportId: string;
    reportName: string;
    status: SummaryStatus;
    promptVersion: string;
    text: string;
    snapshot: ReportSnapshot;
    createdAt: string;
    updatedAt: string;
    approvedAt: string | null;
}

export interface ReportSummaryPage {
    content: ReportAiSummary[];
    page: { number: number; totalPages: number; totalElements: number };
}

export interface SummarySearch {
    query: string;
    status: '' | SummaryStatus;
}

/** Calls the reports REST API that only managers may use. */
@Service()
export class ReportApi {
    private readonly http = inject(HttpClient);
    private readonly url = '/api/reports';

    list(search: ReportSearch, page: number) {
        const params = new HttpParams()
            .set('name', search.name.trim())
            .set('sort', search.sort)
            .set('page', page);
        return this.http.get<ReportPage>(this.url, { params });
    }

    get(id: string) {
        return this.http.get<ReportDetail>(`${this.url}/${id}`);
    }

    create(fields: ReportFields) {
        return this.http.post<ReportSummary>(this.url, requestBody(fields));
    }

    update(report: ReportSummary, fields: ReportFields) {
        return this.http.put<ReportSummary>(`${this.url}/${report.id}`, {
            ...requestBody(fields),
            version: report.version,
        });
    }

    delete(id: string) {
        return this.http.delete<void>(`${this.url}/${id}`);
    }

    send({ id, version }: ReportSummary, recipient: string) {
        return this.http.post<void>(`${this.url}/${id}/send`, { recipient, version });
    }

    listSummaries(reportId: string, search: SummarySearch, page: number) {
        let params = new HttpParams()
            .set('reportId', reportId)
            .set('query', search.query.trim())
            .set('page', page);
        if (search.status) params = params.set('status', search.status);
        return this.http.get<ReportSummaryPage>('/api/report-summaries', { params });
    }

    generateSummary(reportId: string) {
        return this.http.post<ReportAiSummary>(`${this.url}/${reportId}/summaries`, {});
    }

    updateSummary(summary: ReportAiSummary, text: string) {
        return this.http.put<ReportAiSummary>(`/api/report-summaries/${summary.id}`, {
            version: summary.version,
            text: text.trim(),
        });
    }

    approveSummary(summary: ReportAiSummary) {
        return this.http.post<ReportAiSummary>(`/api/report-summaries/${summary.id}/approve`, {
            version: summary.version,
        });
    }

    deleteSummary(summary: ReportAiSummary) {
        return this.http.delete<void>(`/api/report-summaries/${summary.id}`, {
            params: new HttpParams().set('version', summary.version),
        });
    }
}

function requestBody(fields: ReportFields) {
    const filters: ReportFilter[] = [];
    if (fields.tableName.trim()) filters.push({ field: 'TABLE', value: fields.tableName.trim() });
    if (fields.source) filters.push({ field: 'SOURCE', value: fields.source });
    return {
        name: fields.name.trim(),
        fromDate: fields.fromDate,
        untilDate: fields.untilDate,
        filters,
    };
}

export function reportFilter(report: ReportSummary, field: ReportFilterField): string {
    return report.filters.find((filter) => filter.field === field)?.value ?? '';
}

export function formatReportDate(date: string): string {
    return date.split('-').reverse().join('.');
}

export function formatDateRange(report: ReportSummary): string {
    const from = formatReportDate(report.fromDate);
    const until = formatReportDate(report.untilDate);
    return from === until ? from : `${from} – ${until}`;
}

export function formatReportFilter(filter: ReportFilter): string {
    if (filter.field === 'TABLE') return `Tisch: ${filter.value}`;
    return `Quelle: ${SOURCE_LABELS[filter.value as ReportSource] ?? filter.value}`;
}

export function formatReportFilters(filters: ReportFilter[]): string {
    return filters.length === 0 ? 'Alle Bestellungen' : filters.map(formatReportFilter).join(' · ');
}

// The backend sends German messages for business errors, e.g. an outdated version.
export function reportErrorMessage(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;
    if (error.status === 0) return 'Der Server ist nicht erreichbar.';
    const body: unknown = error.error;
    if (body && typeof body === 'object' && 'detail' in body && typeof body.detail === 'string') {
        return body.detail;
    }
    return fallback;
}
