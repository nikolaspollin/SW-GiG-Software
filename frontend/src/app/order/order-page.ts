import { CurrencyPipe, DatePipe } from '@angular/common';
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
import { BehaviorSubject, catchError, combineLatest, EMPTY, finalize, map, switchMap } from 'rxjs';
import { readGuestAccess } from '../shared/guest-access';
import {
    GuestOrder,
    GuestQuestion,
    ORDER_STATUS,
    OrderApi,
    OrderCorrection,
    orderErrorMessage,
} from './order-api';
import { QuestionReply } from './question-reply';

const CORRECTION_STATUS: Record<OrderCorrection['status'], string> = {
    PENDING: 'Waiting for the kitchen or bar',
    APPLIED: 'Applied',
    REJECTED: 'Not possible',
    CANCELLED: 'Withdrawn',
};

/** One order with its status, its corrections and the questions staff asked about it. */
@Component({
    selector: 'app-order-page',
    imports: [CurrencyPipe, DatePipe, QuestionReply, RouterLink],
    templateUrl: './order-page.html',
    styleUrl: './order-page.css',
})
export class OrderPage implements OnInit {
    private readonly api = inject(OrderApi);
    private readonly route = inject(ActivatedRoute);
    private readonly destroyRef = inject(DestroyRef);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    readonly hasAccess = signal(false);
    readonly order = signal<GuestOrder | null>(null);
    readonly loading = signal(false);
    readonly error = signal('');
    readonly statusLabels = ORDER_STATUS;
    readonly correctionLabels = CORRECTION_STATUS;
    readonly refresh = new BehaviorSubject<void>(undefined);

    constructor() {
        // Screen readers start at the confirmation instead of the previous page's position.
        afterNextRender(() => this.heading().nativeElement.focus());
    }

    ngOnInit() {
        const token = readGuestAccess();
        this.hasAccess.set(!!token);
        if (!token) return;

        const orderId = this.route.paramMap.pipe(map((params) => params.get('orderId') ?? ''));
        combineLatest([orderId, this.refresh])
            .pipe(
                switchMap(([id]) => {
                    this.loading.set(true);
                    this.error.set('');
                    // A refreshed order stays visible, so unsent replies are kept.
                    if (this.order()?.id !== id) this.order.set(null);
                    return this.api.getOrder(token, id).pipe(
                        catchError((error: unknown) => {
                            this.error.set(orderErrorMessage(error));
                            return EMPTY;
                        }),
                        finalize(() => this.loading.set(false)),
                    );
                }),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe((order) => this.order.set(order));
    }

    showReply(answered: GuestQuestion) {
        this.order.update(
            (order) =>
                order && {
                    ...order,
                    clarifications: order.clarifications.map((question) =>
                        question.id === answered.id ? answered : question,
                    ),
                },
        );
    }

    describe(change: OrderCorrection['changes'][number]) {
        const { productName, previousQuantity, quantity, previousNote, note } = change;
        if (quantity === 0) return `${productName}: ${previousQuantity} × removed`;
        const amount =
            quantity === previousQuantity
                ? `${quantity} ×`
                : `${previousQuantity} × → ${quantity} ×`;
        const newNote = note ? `, note: ${note}` : ', without note';
        return `${productName}: ${amount}${note === previousNote ? '' : newNote}`;
    }
}
