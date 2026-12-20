import {
    afterNextRender,
    Component,
    DestroyRef,
    ElementRef,
    inject,
    Injector,
    OnInit,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize, Observable } from 'rxjs';
import { CartItem, ItemInput, Product } from '../cart/cart-api';
import { ItemEditor } from '../cart/item-editor';
import { STAFF_EDITOR_TEXTS } from '../cart/item-editor-texts';
import { Page, ServiceDraftApi, serviceErrorMessage, TableDraft } from './service-draft-api';

const euro = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' });

/** Service staff manage the draft order of one table. Its guests see the same draft as their cart. */
@Component({
    selector: 'app-table-draft-page',
    imports: [FormField, ItemEditor, RouterLink],
    templateUrl: './table-draft-page.html',
    styleUrls: ['../shared/styles/management-page.css', './table-draft-page.css'],
})
export class TableDraftPage implements OnInit {
    private readonly api = inject(ServiceDraftApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly sessionId = inject(ActivatedRoute).snapshot.paramMap.get('sessionId') ?? '';
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    private returnFocus: HTMLElement | null = null;
    private appliedName = '';

    readonly table = signal<TableDraft | null>(null);
    readonly products = signal<Page<Product> | null>(null);
    // Without an item the editor adds the product, otherwise it changes the item.
    readonly editor = signal<{ product: Product; item: CartItem | null } | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly message = signal('');
    readonly productSearch = signal({ name: '' });
    readonly productForm = form(this.productSearch, (path) => maxLength(path.name, 255));
    readonly editorTexts = STAFF_EDITOR_TEXTS;
    readonly formatPrice = euro.format;

    ngOnInit() {
        this.reload();
    }

    reload() {
        this.run(
            this.api.getDraft(this.sessionId),
            (table) => {
                this.table.set(table);
                if (!this.products()) this.loadProducts(0);
            },
            'Der Entwurf konnte nicht geladen werden.',
        );
    }

    searchProducts(event: Event) {
        event.preventDefault();
        if (this.busy() || this.productForm().invalid()) return;
        this.appliedName = this.productSearch().name;
        this.loadProducts(0);
    }

    loadProducts(page: number) {
        this.run(
            this.api.searchProducts(this.appliedName, page),
            (products) => this.products.set(products),
            'Die Produkte konnten nicht geladen werden.',
        );
    }

    add(product: Product, event: Event) {
        this.returnFocus = event.currentTarget as HTMLElement;
        this.message.set('');
        this.error.set('');
        this.editor.set({ product, item: null });
    }

    edit(item: CartItem, event: Event) {
        this.returnFocus = event.currentTarget as HTMLElement;
        this.run(
            this.api.getProduct(item.productId),
            (product) => this.editor.set({ product, item }),
            'Das Produkt konnte nicht geladen werden.',
        );
    }

    save(input: ItemInput) {
        const open = this.editor();
        if (!open) return;
        this.run(
            open.item
                ? this.api.updateItem(this.sessionId, open.item.id, input)
                : this.api.addItem(this.sessionId, input),
            (table) => {
                this.editor.set(null);
                this.showChange(table, `${open.product.name} gespeichert.`);
            },
            'Die Position konnte nicht gespeichert werden.',
        );
    }

    remove(item: CartItem) {
        this.run(
            this.api.removeItem(this.sessionId, item.id),
            (table) => this.showChange(table, `${item.name} entfernt.`),
            'Die Position konnte nicht entfernt werden.',
        );
    }

    closeEditor() {
        this.editor.set(null);
        // The button that opened the editor is disabled until the page is rendered again.
        afterNextRender(() => this.returnFocus?.focus(), { injector: this.injector });
    }

    private showChange(table: TableDraft, message: string) {
        this.table.set(table);
        this.message.set(`${message} Es wurde noch nichts bestellt.`);
        this.heading().nativeElement.focus();
    }

    private run<T>(request: Observable<T>, apply: (result: T) => void, fallback: string) {
        if (this.busy()) return;
        this.busy.set(true);
        this.error.set('');
        this.message.set('');
        let result: { value: T } | null = null;
        request
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                // Applied once the page is no longer busy, so it may start the next request.
                finalize(() => {
                    this.busy.set(false);
                    if (result && !this.destroyRef.destroyed) apply(result.value);
                }),
            )
            .subscribe({
                next: (value) => (result = { value }),
                error: (error: unknown) => this.error.set(serviceErrorMessage(error, fallback)),
            });
    }
}
