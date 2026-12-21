import { DatePipe } from '@angular/common';
import { Component, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { catchError, EMPTY, expand, of, switchMap, tap, timer } from 'rxjs';
import { serviceErrorMessage } from './service-draft-api';
import { ServiceOrder, ServiceOrderApi } from './service-order-api';

const RECEIPT_CHECKS = 6;
const RECEIPT_CHECK_DELAY = 2000;
const euro = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' });

/** What the table has ordered so far, and whether requested confirmations were sent. */
@Component({
    selector: 'app-table-orders',
    imports: [DatePipe],
    template: `
        <section aria-labelledby="orders-title">
            <h2 id="orders-title">Bestellungen des Tisches</h2>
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
                </article>
            } @empty {
                @if (orders()) {
                    <p>Noch nichts bestellt.</p>
                }
            }
        </section>
    `,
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
    `,
})
export class TableOrders {
    private readonly api = inject(ServiceOrderApi);

    readonly sessionId = input.required<string>();
    // The orders are loaded again whenever this changes.
    readonly revision = input(0);

    readonly orders = signal<ServiceOrder[] | null>(null);
    readonly error = signal('');
    readonly formatPrice = euro.format;
    private readonly request = computed(() => ({
        sessionId: this.sessionId(),
        revision: this.revision(),
    }));

    constructor() {
        toObservable(this.request)
            .pipe(
                switchMap(({ sessionId }) => this.load(sessionId)),
                takeUntilDestroyed(),
            )
            .subscribe();
    }

    // Emails are sent after the order is placed, so pending ones are checked again for a moment.
    private load(sessionId: string) {
        return this.api.listOrders(sessionId).pipe(
            expand((orders, check) =>
                check < RECEIPT_CHECKS &&
                orders.some((order) => order.receipt?.status === 'PENDING')
                    ? timer(RECEIPT_CHECK_DELAY).pipe(
                          switchMap(() => this.api.listOrders(sessionId)),
                      )
                    : EMPTY,
            ),
            tap((orders) => {
                this.orders.set(orders);
                this.error.set('');
            }),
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
