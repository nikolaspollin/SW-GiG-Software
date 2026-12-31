import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
    Component,
    computed,
    DestroyRef,
    inject,
    linkedSignal,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength, min, required, validate } from '@angular/forms/signals';
import {
    catchError,
    EMPTY,
    exhaustMap,
    finalize,
    forkJoin,
    map,
    Observable,
    Subscription,
    tap,
    timer,
} from 'rxjs';
import { Pagination } from '../shared/management/pagination';
import { PreparationApi, preparationErrorMessage } from './preparation-api';
import { PreparationBatches } from './preparation-batches';
import { ShortageInbox } from './shortage-inbox';
import { TicketAmendment } from './ticket-amendment';
import {
    QueueAccess,
    QueueStation,
    Shortage,
    ShortageInput,
    StationAmendment,
    Ticket,
    TicketApi,
    TicketFilters,
    TicketPage,
    TicketStatus,
} from './ticket-api';
import { TicketReason } from './ticket-reason';
import { TicketShortage } from './ticket-shortage';

const EMPTY_FILTERS: TicketFilters = { tableName: '', status: 'OPEN', from: '', until: '' };

/** Kitchen and bar work on their own queues. Service sees the ready tickets together. */
@Component({
    selector: 'app-preparation-tickets-page',
    imports: [
        Pagination,
        DatePipe,
        FormField,
        PreparationBatches,
        ShortageInbox,
        TicketAmendment,
        TicketReason,
        TicketShortage,
    ],
    templateUrl: './preparation-tickets-page.html',
    styleUrls: ['../shared/styles/management-page.css', './preparation-tickets-page.css'],
})
export class PreparationTicketsPage {
    private readonly api = inject(TicketApi);
    private readonly stations = inject(PreparationApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly inbox = viewChild(ShortageInbox);
    private polling?: Subscription;
    private appliedFilters = EMPTY_FILTERS;

    readonly access = signal<QueueAccess | null>(null);
    readonly station = signal<QueueStation | null>(null);
    readonly results = signal<TicketPage | null>(null);
    readonly amendments = signal<StationAmendment[]>([]);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly loadError = signal('');
    readonly message = signal('');
    readonly filters = signal<TicketFilters>(EMPTY_FILTERS);
    readonly filterForm = form(this.filters, (path) => maxLength(path.tableName, 120));
    private readonly capacity = computed(() => this.results()?.station?.capacity);
    readonly availability = linkedSignal(() => ({
        capacity: this.capacity() ?? 1,
        acceptingOrders: this.station()?.acceptingOrders ?? false,
    }));
    readonly availabilityForm = form(this.availability, (path) => {
        required(path.capacity);
        min(path.capacity, 1);
        validate(path.capacity, ({ value }) =>
            Number.isInteger(value()) ? null : { kind: 'integer' },
        );
    });
    readonly statuses = {
        QUEUED: 'Wartet',
        IN_PROGRESS: 'In Arbeit',
        READY: 'Servierbereit',
        DELIVERED: 'Ausgeliefert',
        CANCELLED: 'Storniert',
    };
    readonly workload = computed(() => {
        const result = this.results();
        if (!result?.station) return null;
        const count = (status: TicketStatus) =>
            result.content.filter((ticket) => ticket.status === status).length;
        return {
            waiting: count('QUEUED'),
            preparing: count('IN_PROGRESS'),
            ready: count('READY'),
            capacity: result.station.capacity,
        };
    });
    readonly destinations = computed(() => {
        const current = this.station();
        const access = this.access();
        if (!access?.manager || !current) return [];
        return access.stations.filter(
            (s) => s.active && s.type === current.type && s.id !== current.id,
        );
    });

    ngOnInit() {
        this.refresh();
    }

    refresh() {
        this.polling?.unsubscribe();
        this.busy.set(true);
        this.api
            .access()
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (access) => {
                    this.access.set(access);
                    this.busy.set(false);
                    this.loadError.set('');
                    const current = this.station();
                    const selected = access.stations.find((s) => s.id === current?.id);
                    if (selected || (!current && access.service)) {
                        this.station.set(selected ?? null);
                        this.load(this.results()?.page.number ?? 0);
                    } else {
                        this.select(access.stations[0] ?? null);
                    }
                },
                error: (error) => {
                    this.access.set(null);
                    this.results.set(null);
                    this.busy.set(false);
                    this.loadError.set(
                        preparationErrorMessage(
                            error,
                            'Die Stationen konnten nicht geladen werden.',
                        ),
                    );
                },
            });
    }

    select(station: QueueStation | null) {
        this.station.set(station);
        this.filterForm().reset(EMPTY_FILTERS);
        this.search();
    }

    search() {
        const filters = this.filters();
        this.error.set('');
        this.message.set('');
        if (filters.from && filters.until && filters.from >= filters.until) {
            this.error.set('Das Ende muss nach dem Beginn liegen.');
            return;
        }
        this.appliedFilters = filters;
        this.results.set(null);
        if (this.station() || this.access()?.service) this.load(0);
    }

    load(page: number) {
        this.polling?.unsubscribe();
        this.polling = timer(0, 2000)
            .pipe(
                tap(() => this.inbox()?.results.reload()),
                exhaustMap(() =>
                    forkJoin([
                        this.api.list(this.station(), this.appliedFilters, page),
                        this.api.amendments(this.station()),
                    ]).pipe(
                        catchError((error: unknown) => {
                            if (
                                error instanceof HttpErrorResponse &&
                                [401, 403].includes(error.status)
                            ) {
                                this.polling?.unsubscribe();
                                this.access.set(null);
                                this.results.set(null);
                            }
                            this.loadError.set(
                                preparationErrorMessage(error, 'Aktualisierung fehlgeschlagen.'),
                            );
                            return EMPTY;
                        }),
                    ),
                ),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe(([result, amendments]) => {
                this.loadError.set('');
                const current = this.station();
                const fresh = result.station;
                if (
                    current &&
                    fresh &&
                    (current.active !== fresh.active ||
                        current.acceptingOrders !== fresh.acceptingOrders ||
                        current.name !== fresh.name ||
                        current.type !== fresh.type)
                ) {
                    this.refresh();
                    return;
                }
                if (page > 0 && !result.content.length) {
                    this.load(Math.max(0, result.page.totalPages - 1));
                    return;
                }
                this.results.set(result);
                this.amendments.set(amendments);
            });
    }

    saveAvailability(event: Event) {
        event.preventDefault();
        const result = this.results();
        if (!result?.station || !result.canChangeAvailability || this.availabilityForm().invalid())
            return;
        this.save(
            this.stations.changeAvailability(result.station.id, this.availability()),
            'Annahme und Kapazität gespeichert.',
        );
    }

    tableLabel(name: string) {
        return /^tisch\b/i.test(name) ? name : `Tisch ${name}`;
    }

    advance(ticket: Ticket) {
        if (ticket.status === 'QUEUED') {
            this.save(this.api.changeStatus(ticket.id, 'IN_PROGRESS'), 'Auftrag gestartet.');
        } else if (ticket.status === 'IN_PROGRESS') {
            this.save(this.api.changeStatus(ticket.id, 'READY'), 'Auftrag ist servierbereit.');
        } else if (ticket.status === 'READY') {
            const delivery = this.api.deliver(ticket).pipe(
                map((order) => {
                    if (order?.status === 'DELIVERED')
                        return 'Bestellung vollständig ausgeliefert.';
                    if (order?.status === 'IN_PROGRESS')
                        return 'Ausgeliefert. Weitere Positionen sind noch offen.';
                    return 'Auslieferung bestätigt.';
                }),
            );
            this.save(delivery);
        }
    }

    togglePriority(ticket: Ticket, reason?: string) {
        this.save(
            this.api.changePriority(ticket.id, !ticket.urgent, reason),
            'Priorität geändert.',
        );
    }

    cancel(id: string, reason: string) {
        this.save(this.api.cancel(id, reason), 'Auftrag storniert.');
    }

    report(ticket: Ticket, data: ShortageInput) {
        this.save(this.api.report(ticket, data), 'Meldung an den Service gesendet.');
    }

    decide(report: Shortage, remaining: Record<string, number>) {
        const corrected = Object.keys(remaining).length > 0;
        this.save(
            this.api.decide(report, remaining),
            corrected ? 'Bestellung korrigiert.' : 'Auftrag wird fortgesetzt.',
        );
    }

    withdraw(report: Shortage) {
        this.save(this.api.withdraw(report), 'Meldung zurückgezogen.');
    }

    reassign(id: string, stationId: string) {
        this.save(this.api.reassign(id, stationId), 'Auftrag verschoben.');
    }

    amendmentsOf(ticket: Ticket) {
        return this.amendments().filter((amendment) => amendment.ticketId === ticket.id);
    }

    approve(amendment: StationAmendment) {
        this.save(this.api.approve(amendment), 'Korrektur freigegeben.');
    }

    reject(amendment: StationAmendment, reason: string) {
        this.save(this.api.reject(amendment, reason), 'Korrektur abgelehnt.');
    }

    private save(request: Observable<void | string>, message = '') {
        if (this.busy() || this.loadError()) return;
        this.polling?.unsubscribe();
        this.busy.set(true);
        this.error.set('');
        this.message.set('');
        request
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => {
                    this.busy.set(false);
                    if (!this.destroyRef.destroyed) this.load(this.results()?.page.number ?? 0);
                }),
            )
            .subscribe({
                next: (result) => this.message.set(result || message),
                error: (error) =>
                    this.error.set(
                        preparationErrorMessage(error, 'Änderung konnte nicht gespeichert werden.'),
                    ),
            });
    }
}
