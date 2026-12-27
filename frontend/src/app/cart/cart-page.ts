import { CurrencyPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
    Component,
    DestroyRef,
    ElementRef,
    inject,
    OnInit,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom, Observable } from 'rxjs';
import { newSubmissionKey, OrderApi } from '../order/order-api';
import { OrderItemEditor } from '../shared/order-item-editor/order-item-editor';
import type { CartItem, ItemInput, Product } from '../shared/order-item-editor/order-item-models';
import { Cart, CartApi } from './cart-api';
import { GUEST_ACCESS_KEY, readGuestAccess } from './guest-access';

interface OpenEditor {
    item: CartItem;
    product: Product;
}

@Component({
    selector: 'app-cart-page',
    imports: [CurrencyPipe, OrderItemEditor, RouterLink],
    templateUrl: './cart-page.html',
    styleUrl: './cart-page.css',
})
export class CartPage implements OnInit {
    private readonly api = inject(CartApi);
    private readonly orders = inject(OrderApi);
    private readonly route = inject(ActivatedRoute);
    private readonly router = inject(Router);
    private readonly destroyRef = inject(DestroyRef);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    private token = '';
    // Bumped whenever the table changes, so late responses for the previous table are ignored.
    private sessionRevision = 0;
    private returnFocus: HTMLElement | null = null;
    // Reused when an order attempt fails, so a retry cannot place the same order twice.
    // Only for the cart version it was created for: a changed cart is a new order.
    private submission: { key: string; cartVersion: string } | null = null;

    readonly hasAccess = signal(false);
    readonly cart = signal<Cart | null>(null);
    readonly editor = signal<OpenEditor | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly message = signal('');

    ngOnInit() {
        this.route.fragment
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((fragment) => this.useAccessFrom(fragment));
        this.destroyRef.onDestroy(() => this.sessionRevision++);
    }

    async reload() {
        await this.run(
            (token) => this.api.getCart(token),
            (cart) => {
                this.cart.set(cart);
                this.editor.set(null);
            },
        );
    }

    async edit(item: CartItem, event: Event) {
        this.returnFocus = event.currentTarget as HTMLElement;
        await this.run(
            (token) => this.api.getProduct(token, item.productId),
            (product) => this.editor.set({ item, product }),
        );
    }

    closeEditor() {
        this.editor.set(null);
        this.returnFocus?.focus();
    }

    async save(input: ItemInput) {
        const item = this.editor()?.item;
        if (!item) return;

        await this.run(
            (token) => this.api.updateItem(token, item.id, input),
            (cart) => {
                this.cart.set(cart);
                this.editor.set(null);
                this.message.set('Cart saved. Nothing has been ordered yet.');
                this.heading().nativeElement.focus();
            },
        );
    }

    async remove(item: CartItem) {
        await this.run(
            (token) => this.api.removeItem(token, item.id),
            (cart) => {
                this.cart.set(cart);
                this.message.set(`${item.name} removed.`);
                this.heading().nativeElement.focus();
            },
        );
    }

    async check() {
        await this.run(
            (token) => this.api.validate(token),
            (cart) => {
                this.cart.set(cart);
                this.message.set('Your cart is valid. Nothing has been ordered yet.');
            },
        );
    }

    async placeOrder() {
        const cartVersion = this.cart()?.version;
        if (!cartVersion) return;
        if (this.submission?.cartVersion !== cartVersion) {
            this.submission = { key: newSubmissionKey(), cartVersion };
        }
        const { key } = this.submission;

        await this.run(
            (token) => this.orders.submit(token, key, cartVersion),
            (order) => {
                this.submission = null;
                void this.router.navigate(['/orders', order.id]);
            },
        );
    }

    // The table's QR code opens the page with #access=<token>. The token is kept in
    // sessionStorage and removed from the address bar so it is not shared by accident.
    private useAccessFrom(fragment: string | null) {
        const incoming = new URLSearchParams(fragment ?? '').get('access');
        if (incoming) {
            sessionStorage.setItem(GUEST_ACCESS_KEY, incoming);
            void this.router.navigate([], {
                relativeTo: this.route,
                fragment: undefined,
                replaceUrl: true,
            });
        }

        const token = readGuestAccess();
        if (token === this.token) return;

        this.token = token;
        this.sessionRevision++;
        this.submission = null;
        this.busy.set(false);
        this.cart.set(null);
        this.editor.set(null);
        this.hasAccess.set(!!token);
        if (token) void this.reload();
    }

    private async run<T>(request: (token: string) => Observable<T>, apply: (result: T) => void) {
        if (this.busy()) return;

        const token = this.token;
        const revision = this.sessionRevision;
        const isCurrent = () => revision === this.sessionRevision;

        this.busy.set(true);
        this.error.set('');
        this.message.set('');
        try {
            const result = await firstValueFrom(request(token));
            if (isCurrent()) apply(result);
        } catch (error: unknown) {
            if (isCurrent()) await this.showError(error, token, isCurrent);
        } finally {
            if (isCurrent()) this.busy.set(false);
        }
    }

    private async showError(error: unknown, token: string, isCurrent: () => boolean) {
        const detail: unknown = error instanceof HttpErrorResponse ? error.error?.detail : null;
        this.error.set(
            typeof detail === 'string'
                ? detail
                : 'Could not reach the restaurant. Please try again.',
        );
        if (!(error instanceof HttpErrorResponse)) return;

        // The cart changed before the order was placed. Show it again so the guest can check it.
        const currentCart: Cart | undefined = error.status === 409 ? error.error?.cart : undefined;
        if (currentCart) {
            this.cart.set(currentCart);
            this.editor.set(null);
            return;
        }
        if (error.status === 422) {
            // The menu changed in the meantime. Reload so the affected items show their problems.
            try {
                const cart = await firstValueFrom(this.api.getCart(token));
                if (isCurrent()) this.cart.set(cart);
            } catch {
                // keep showing the original error
            }
        }
        if ([401, 403, 409].includes(error.status)) {
            this.cart.set(null);
            this.editor.set(null);
        }
    }
}
