import { CurrencyPipe, DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
    afterNextRender,
    Component,
    DestroyRef,
    ElementRef,
    inject,
    OnInit,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { catchError, map, of, switchMap, tap } from 'rxjs';
import { readGuestAccess } from '../shared/guest-access';
import { Order, OrderApi } from './order-api';

// Confirmation shown after placing an order. Reloading the page loads the order again.
@Component({
    selector: 'app-order-page',
    imports: [CurrencyPipe, DatePipe, RouterLink],
    templateUrl: './order-page.html',
    styleUrl: './order-page.css',
})
export class OrderPage implements OnInit {
    private readonly api = inject(OrderApi);
    private readonly route = inject(ActivatedRoute);
    private readonly destroyRef = inject(DestroyRef);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    readonly hasAccess = signal(false);
    readonly order = signal<Order | null>(null);
    readonly loading = signal(false);
    readonly error = signal('');

    constructor() {
        // Screen readers start at the confirmation instead of the previous page's position.
        afterNextRender(() => this.heading().nativeElement.focus());
    }

    ngOnInit() {
        const token = readGuestAccess();
        this.hasAccess.set(!!token);
        if (!token) return;

        this.route.paramMap
            .pipe(
                map((params) => params.get('orderId') ?? ''),
                tap(() => {
                    this.loading.set(true);
                    this.error.set('');
                    this.order.set(null);
                }),
                switchMap((orderId) =>
                    this.api.getOrder(token, orderId).pipe(
                        catchError((error: unknown) => {
                            this.error.set(describe(error));
                            return of(null);
                        }),
                    ),
                ),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe((order) => {
                this.order.set(order);
                this.loading.set(false);
            });
    }
}

function describe(error: unknown) {
    const detail: unknown = error instanceof HttpErrorResponse ? error.error?.detail : null;
    return typeof detail === 'string'
        ? detail
        : 'Could not reach the restaurant. Please try again.';
}
