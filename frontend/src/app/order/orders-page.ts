import { CurrencyPipe, DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { readGuestAccess } from '../shared/guest-access';
import { Order, OrderApi } from './order-api';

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

    readonly hasAccess = !!this.token;
    readonly orders = signal<Order[] | null>(null);
    readonly loading = signal(false);
    readonly error = signal('');

    ngOnInit() {
        if (this.hasAccess) this.reload();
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
                    const detail: unknown =
                        error instanceof HttpErrorResponse ? error.error?.detail : null;
                    this.error.set(
                        typeof detail === 'string'
                            ? detail
                            : 'Could not reach the restaurant. Please try again.',
                    );
                },
            });
    }
}
