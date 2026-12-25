import { DatePipe } from '@angular/common';
import {
    Component,
    computed,
    DestroyRef,
    ElementRef,
    inject,
    input,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { catchError, EMPTY, expand, finalize, Observable, of, switchMap, tap, timer } from 'rxjs';
import type { Order } from '../order/order-api';
import {
    Amendment,
    AMENDMENT_STATUS,
    AmendmentApi,
    amendmentErrorMessage,
    AmendmentInput,
} from './amendment-api';
import { AmendmentEditor } from './amendment-editor';
import { AmendmentSummary } from './amendment-summary';
import { OrderClarifications } from './order-clarifications';
import { serviceErrorMessage } from './service-draft-api';
import { ServiceOrder, ServiceOrderApi } from './service-order-api';

const RECEIPT_CHECKS = 6;
const RECEIPT_CHECK_DELAY = 2000;
const euro = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' });

interface OpenEditor {
    order: Order;
    // null for a new amendment
    amendment: Amendment | null;
}

/** What the table has ordered so far, with its confirmations, corrections and clarifications. */
@Component({
    selector: 'app-table-orders',
    imports: [AmendmentEditor, AmendmentSummary, DatePipe, OrderClarifications],
    template: `
        <section aria-labelledby="orders-title">
            <h2 id="orders-title" tabindex="-1" #heading>Bestellungen des Tisches</h2>
            <p aria-live="polite">{{ message() }}</p>
            @if (error()) {
                <p class="error" role="alert">{{ error() }}</p>
            }
            @for (entry of orders(); track entry.order.id) {
                <article>
                    <h3>
                        {{ entry.order.submittedAt | date: 'dd.MM., HH:mm' }} Uhr ·
                        {{ entry.order.source === 'SERVICE' ? 'Service' : 'Gast' }}
                    </h3>
                    <ul>
                        @for (item of entry.order.items; track item.id) {
                            <li>{{ item.quantity }} × {{ item.name }}</li>
                        }
                    </ul>
                    <p>{{ formatPrice(entry.order.total) }}</p>
                    @if (entry.receipt; as receipt) {
                        <p [class.error]="receipt.status === 'FAILED'" aria-live="polite">
                            @switch (receipt.status) {
                                @case ('SENT') {
                                    Bestätigung an {{ receipt.email }} gesendet.
                                }
                                @case ('FAILED') {
                                    Bestätigung an {{ receipt.email }} konnte nicht gesendet werden.
                                    Die Bestellung ist trotzdem gültig.
                                }
                                @default {
                                    Bestätigung an {{ receipt.email }} wird gesendet …
                                }
                            }
                        </p>
                    }
                    @for (amendment of entry.amendments; track amendment.id) {
                        <div class="amendment">
                            <app-amendment-summary [amendment]="amendment" />
                            @if (amendment.status === 'PENDING') {
                                <div class="actions">
                                    <button
                                        type="button"
                                        (click)="openEditor(entry.order, amendment)"
                                        [disabled]="locked()"
                                    >
                                        Korrektur bearbeiten
                                    </button>
                                    <button
                                        type="button"
                                        class="danger"
                                        (click)="cancel(amendment)"
                                        [disabled]="locked()"
                                    >
                                        Korrektur zurückziehen
                                    </button>
                                </div>
                            }
                        </div>
                    }
                    <app-order-clarifications [entry]="entry" (changed)="reload()" />
                    @if (editor(); as open) {
                        @if (open.order.id === entry.order.id) {
                            <app-amendment-editor
                                [order]="open.order"
                                [amendment]="open.amendment"
                                [busy]="busy()"
                                (saved)="save(open, $event)"
                                (cancelled)="closeEditor()"
                            />
                        }
                    } @else if (entry.order.items.length) {
                        <button
                            type="button"
                            (click)="openEditor(entry.order)"
                            [disabled]="locked()"
                        >
                            Bestellung korrigieren
                        </button>
                    }
                </article>
            } @empty {
                @if (orders()) {
                    <p>Noch nichts bestellt.</p>
                }
            }
        </section>
    `,
    styleUrl: '../shared/styles/management-actions.css',
    styles: `
        section {
            margin-top: 2rem;
        }
        h2 {
            margin: 0 0 1rem;
            font-size: 1.2rem;
        }
        h3,
        p {
            margin: 0;
            overflow-wrap: anywhere;
        }
        h3 {
            font-size: 1rem;
        }
        ul {
            margin: 0.5rem 0;
        }
        article {
            padding: 1rem 0;
            border-top: 1px solid #dce2dd;
        }
        .amendment {
            margin: 0.75rem 0;
            padding-left: 0.75rem;
            border-left: 3px solid #476357;
        }
    `,
})
export class TableOrders {
    private readonly api = inject(ServiceOrderApi);
    private readonly amendmentApi = inject(AmendmentApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    readonly sessionId = input.required<string>();
    // The orders are loaded again whenever this changes.
    readonly revision = input(0);

    readonly orders = signal<ServiceOrder[] | null>(null);
    readonly error = signal('');
    readonly message = signal('');
    readonly busy = signal(false);
    // Keeps the order as it was opened, so loading the orders again does not reset the form.
    readonly editor = signal<OpenEditor | null>(null);
    readonly locked = computed(() => this.busy() || !!this.editor());
    private readonly changes = signal(0);
    readonly formatPrice = euro.format;
    private readonly request = computed(() => ({
        sessionId: this.sessionId(),
        revision: this.revision(),
        changes: this.changes(),
    }));

    constructor() {
        toObservable(this.request)
            .pipe(
                switchMap(({ sessionId }) => this.load(sessionId)),
                takeUntilDestroyed(),
            )
            .subscribe();
    }

    openEditor(order: Order, amendment: Amendment | null = null) {
        this.message.set('');
        this.error.set('');
        this.editor.set({ order, amendment });
    }

    reload() {
        this.changes.update((count) => count + 1);
    }

    closeEditor() {
        this.editor.set(null);
        this.heading().nativeElement.focus();
    }

    save({ order, amendment }: OpenEditor, input: AmendmentInput) {
        this.amend(
            amendment
                ? this.amendmentApi.edit(amendment, input)
                : this.amendmentApi.create(order.id, input),
        );
    }

    cancel(amendment: Amendment) {
        this.amend(this.amendmentApi.cancel(amendment));
    }

    private amend(request: Observable<Amendment>) {
        this.busy.set(true);
        this.message.set('');
        this.error.set('');
        request
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.busy.set(false)),
            )
            .subscribe({
                next: ({ status }) => {
                    this.message.set(`Korrektur: ${AMENDMENT_STATUS[status]}.`);
                    this.reload();
                    this.closeEditor();
                },
                error: (error: unknown) =>
                    this.error.set(
                        amendmentErrorMessage(
                            error,
                            'Die Korrektur konnte nicht gespeichert werden.',
                        ),
                    ),
            });
    }

    // Emails are sent after the order is placed, so pending ones are checked again for a moment.
    private load(sessionId: string) {
        this.error.set('');
        return this.api.listOrders(sessionId).pipe(
            expand((orders, check) =>
                check < RECEIPT_CHECKS &&
                orders.some((order) => order.receipt?.status === 'PENDING')
                    ? timer(RECEIPT_CHECK_DELAY).pipe(
                          switchMap(() => this.api.listOrders(sessionId)),
                      )
                    : EMPTY,
            ),
            tap((orders) => this.orders.set(orders)),
            catchError((error: unknown) => {
                this.orders.set(null);
                this.error.set(
                    serviceErrorMessage(error, 'Die Bestellungen konnten nicht geladen werden.'),
                );
                return of(null);
            }),
        );
    }
}
