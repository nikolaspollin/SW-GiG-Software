import { HttpErrorResponse } from '@angular/common/http';
import {
    afterNextRender,
    Component,
    computed,
    DestroyRef,
    ElementRef,
    inject,
    Injector,
    OnInit,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom, type Observable } from 'rxjs';
import { CartApi } from '../cart/cart-api';
import { AllergenPills } from '../shared/allergens/allergen-pills';
import { observeGuestAccess } from '../shared/guest-access';
import { OrderItemEditor } from '../shared/order-item-editor/order-item-editor';
import { GERMAN_EDITOR_TEXTS } from '../shared/order-item-editor/order-item-editor-texts';
import type { ItemInput, Product } from '../shared/order-item-editor/order-item-models';
import { GuestMenuApi } from './api/guest-menu-api';
import type { GuestMenuResponse } from './api/guest-menu-models';

const euro = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' });

/** Shows the current menu and lets guests add items to their table's cart. */
@Component({
    selector: 'app-guest-menu-page',
    imports: [AllergenPills, OrderItemEditor, RouterLink],
    templateUrl: './guest-menu-page.html',
    styleUrls: ['../shared/styles/management-page.css', './guest-menu-page.css'],
})
export class GuestMenuPage implements OnInit {
    private readonly api = inject(GuestMenuApi);
    private readonly cartApi = inject(CartApi);
    private readonly route = inject(ActivatedRoute);
    private readonly router = inject(Router);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    private readonly guestToken = signal('');
    private sessionRevision = 0;
    private returnFocus: HTMLElement | null = null;

    protected readonly response = signal<GuestMenuResponse | null>(null);
    protected readonly loading = signal(false);
    protected readonly error = signal('');
    protected readonly hasAccess = computed(() => !!this.guestToken());

    protected readonly excludedAllergenIds = signal<readonly string[]>([]);
    // Paging and refresh reuse the filter that produced the current page.
    protected readonly appliedExcludedAllergenIds = signal<readonly string[]>([]);

    // The selected product tells the template which card should display the editor.
    protected readonly editor = signal<Product | null>(null);
    protected readonly cartBusy = signal(false);
    protected readonly cartFeedback = signal<{
        productId: string;
        message: string;
        error: boolean;
    } | null>(null);
    protected readonly formatPrice = euro.format;
    protected readonly editorTexts = GERMAN_EDITOR_TEXTS;

    ngOnInit() {
        observeGuestAccess(this.route, this.router)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((token) => this.useGuestAccess(token));
        void this.loadPage();
    }

    protected toggleAllergen(allergenId: string): void {
        this.excludedAllergenIds.update((ids) =>
            ids.includes(allergenId) ? ids.filter((id) => id !== allergenId) : [...ids, allergenId],
        );
    }

    protected applyAllergenFilter(): void {
        void this.loadPage(0, this.excludedAllergenIds());
    }

    protected async loadPage(
        page = this.response()?.page.number ?? 0,
        excludedAllergenIds = this.appliedExcludedAllergenIds(),
    ) {
        if (this.loading() || this.cartBusy() || this.editor()) return;

        const previous = this.response();
        this.loading.set(true);
        this.error.set('');
        this.cartFeedback.set(null);

        try {
            const response = await firstValueFrom(
                this.api
                    .getPage(page, previous?.menu?.id, excludedAllergenIds)
                    .pipe(takeUntilDestroyed(this.destroyRef)),
            );
            if (this.destroyRef.destroyed) return;

            // Apply the menu and page together. The server may have switched to a new menu.
            this.appliedExcludedAllergenIds.set(excludedAllergenIds);
            this.response.set(response);
        } catch {
            if (this.destroyRef.destroyed) return;

            this.error.set(
                'Die Speisekarte konnte nicht geladen werden. Bitte versuche es erneut.',
            );
        } finally {
            if (!this.destroyRef.destroyed) {
                this.loading.set(false);

                // Pagination can replace the content above the buttons or remove the buttons.
                if (previous) {
                    afterNextRender(() => this.heading().nativeElement.focus(), {
                        injector: this.injector,
                    });
                }
            }
        }
    }

    // The order-draft endpoint accepts the guest's table token and returns the product data
    // the editor needs, including current price, availability and extras.
    protected async openEditor(productId: string, event: Event) {
        if (!this.hasAccess() || this.loading() || this.cartBusy() || this.editor()) return;

        this.returnFocus = event.currentTarget as HTMLElement;

        await this.runCartRequest(
            productId,
            (token) => this.cartApi.getProduct(token, productId),
            (product) => {
                if (product.available) {
                    this.editor.set(product);
                } else {
                    this.cartFeedback.set({
                        productId,
                        message: 'Dieses Produkt ist inzwischen ausverkauft.',
                        error: true,
                    });
                }
            },
            'Das Produkt konnte nicht geladen werden.',
        );

        if (!this.destroyRef.destroyed && !this.cartBusy() && !this.editor()) this.restoreFocus();
    }

    // Forward the editor's selection and close it only after the cart accepts the item.
    protected async addItem(input: ItemInput) {
        const product = this.editor();
        if (!product) return;

        await this.runCartRequest(
            product.id,
            (token) => this.cartApi.addItem(token, input),
            () => {
                this.closeEditor();
                this.cartFeedback.set({
                    productId: product.id,
                    message: `${product.name} wurde zum Warenkorb hinzugefügt.`,
                    error: false,
                });
            },
            'Das Produkt konnte nicht zum Warenkorb hinzugefügt werden.',
        );
    }

    protected closeEditor() {
        this.editor.set(null);
        this.cartFeedback.set(null);
        this.restoreFocus();
    }

    private useGuestAccess(token: string) {
        if (token === this.guestToken()) return;

        // A new table closes the old editor and invalidates pending cart responses.
        this.guestToken.set(token);
        this.sessionRevision++;
        this.cartBusy.set(false);
        this.closeEditor();
    }

    private restoreFocus() {
        const trigger = this.returnFocus;
        this.returnFocus = null;
        if (!trigger) return;

        // Wait until Angular has re-enabled the button that opened the editor.
        afterNextRender(() => trigger.focus(), { injector: this.injector });
    }

    // The request callback uses the stored table token. The apply callback handles success.
    // Both calls share the busy state and errors displayed on the product card.
    // Leaving the page ends the request subscription.
    private async runCartRequest<T>(
        productId: string,
        request: (token: string) => Observable<T>,
        apply: (result: T) => void,
        fallback: string,
    ) {
        const token = this.guestToken();
        if (!token || this.cartBusy()) return;

        const revision = this.sessionRevision;
        const isCurrent = () => revision === this.sessionRevision && !this.destroyRef.destroyed;

        this.cartBusy.set(true);
        this.cartFeedback.set(null);

        try {
            const result = await firstValueFrom(
                request(token).pipe(takeUntilDestroyed(this.destroyRef)),
            );
            if (isCurrent()) apply(result);
        } catch (error: unknown) {
            if (!isCurrent()) return;

            const detail: unknown = error instanceof HttpErrorResponse ? error.error?.detail : null;
            this.cartFeedback.set({
                productId,
                message: typeof detail === 'string' ? detail : fallback,
                error: true,
            });
        } finally {
            if (isCurrent()) this.cartBusy.set(false);
        }
    }
}
