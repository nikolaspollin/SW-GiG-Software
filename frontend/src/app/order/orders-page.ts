import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { readGuestAccess } from '../shared/guest-access';
import { GuestOrder, ORDER_STATUS, OrderApi, orderErrorMessage } from './order-api';

/** Everything ordered at the guest's table, by the guests themselves or by service staff. */
@Component({
    selector: 'app-orders-page',
    imports: [CurrencyPipe, DatePipe, RouterLink],
    templateUrl: './orders-page.html',
    styleUrl: './order-page.css',
})
export class OrdersPage implements OnInit {
    private readonly api = inject(OrderApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly token = readGuestAccess();

    readonly statusLabels = ORDER_STATUS;
    readonly hasAccess = !!this.token;
    readonly orders = signal<GuestOrder[] | null>(null);
    readonly loading = signal(false);
    readonly error = signal('');

    ngOnInit() {
        if (this.hasAccess) this.reload();
    }

    openQuestions(order: GuestOrder) {
        return order.clarifications.filter(({ status }) => status === 'SENT').length;
    }

    reload() {
        this.loading.set(true);
        this.error.set('');
        this.api
            .getOrders(this.token)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.loading.set(false)),
            )
            .subscribe({
                next: (orders) => this.orders.set(orders),
                error: (error: unknown) => {
                    this.orders.set(null);
                    this.error.set(orderErrorMessage(error));
                },
            });
    }
}
