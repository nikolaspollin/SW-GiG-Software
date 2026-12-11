import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import type { CategoryResponse } from '../categories/api/category-models';
import type { ProductRequest, ProductResponse } from './api/product-models';
import { ProductEditor } from './editor/product-editor';
import { ProductPage } from './product-page';

const category: CategoryResponse = {
    id: 'drinks',
    displayName: 'Getränke',
    internalName: 'drinks',
    lifecycleStatus: 'ACTIVE',
};

const coffee: ProductResponse = {
    id: 'coffee',
    name: 'Cappuccino',
    description: 'Mit Milchschaum',
    price: 3.25,
    lifecycleStatus: 'ACTIVE',
    available: false,
    category,
};

describe('ProductPage integration', () => {
    let fixture: ComponentFixture<ProductPage>;
    let http: HttpTestingController;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [ProductPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(ProductPage);
        root = fixture.nativeElement;
        fixture.detectChanges();
    });

    afterEach(() => http.verify());

    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    // Product data and category choices come from their respective CRUD APIs.
    async function load(products: ProductResponse[], categories = [category]) {
        http.expectOne({ method: 'GET', url: '/api/products' }).flush(products);

        const categoryRequest = await vi.waitFor(() =>
            http.expectOne({ method: 'GET', url: '/api/categories' }),
        );
        categoryRequest.flush(categories);

        await settle();
    }

    // The card shows the product's key attributes and archived items are read-only.
    it('shows product details and archived products', async () => {
        await load([
            coffee,
            { ...coffee, id: 'espresso', name: 'Espresso', lifecycleStatus: 'ARCHIVED' },
        ]);

        const [active, archived] = root.querySelectorAll('article');
        expect(active.querySelector('h3')?.textContent).toBe('Cappuccino');
        expect(active.textContent).toContain('Getränke');
        expect(active.textContent).toContain('3,25');
        expect(active.textContent).toContain('Ausverkauft');
        expect(active.textContent).toContain('Mit Milchschaum');
        expect(archived.querySelector('.badge')?.textContent?.trim()).toBe('Archiviert');
        expect(archived.querySelector('button')).toBeNull();
    });

    // The real editor receives category choices and its output is forwarded to the product API.
    it('creates a product with the selected category', async () => {
        await load([]);
        root.querySelector<HTMLButtonElement>('.page-header button.primary')!.click();
        fixture.detectChanges();

        // Check if product page passed categories to the editor
        const editorNode = fixture.debugElement.query(By.directive(ProductEditor));
        const editor = editorNode.injector.get(ProductEditor);
        expect(editor.categories()).toEqual([category]);

        const request: ProductRequest = {
            name: coffee.name,
            description: coffee.description,
            price: coffee.price,
            lifecycleStatus: 'ACTIVE',
            available: coffee.available,
            categoryId: category.id,
        };
        editor.saved.emit(request);

        const create = http.expectOne({ method: 'POST', url: '/api/products' });
        expect(create.request.body).toEqual(request);
        create.flush(coffee);
        await settle();

        expect(root.querySelector('app-product-editor')).toBeNull();
        expect(root.querySelector('article h3')?.textContent).toBe(coffee.name);
    });
});
