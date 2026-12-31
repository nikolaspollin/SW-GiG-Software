import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AllergenPage } from './allergen-page';
import type { Allergen } from './api/allergen-models';

const milk: Allergen = { id: 'milk', name: 'Milch' };

describe('AllergenPage integration', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<AllergenPage>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [AllergenPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(AllergenPage);
        root = fixture.nativeElement;
        fixture.detectChanges();

        // jsdom does not implement the native dialog methods.
        const dialog = root.querySelector('dialog')!;
        dialog.showModal = () => dialog.setAttribute('open', '');
        dialog.close = () => dialog.removeAttribute('open');
    });

    afterEach(() => http.verify());

    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    function button(label: string, scope: ParentNode = root): HTMLButtonElement {
        const match = [...scope.querySelectorAll('button')].find(
            (element) => element.textContent?.trim() === label,
        );
        if (!match) throw new Error(`Missing button: ${label}`);
        return match;
    }

    // Trim the entered name before saving, then update the list and its count.
    it('saves a named allergen from the editor', async () => {
        http.expectOne({ method: 'GET', url: '/api/allergens' }).flush([]);
        await settle();

        button('Neues Allergen').click();
        fixture.detectChanges();

        const name = root.querySelector<HTMLInputElement>('#allergen-name')!;
        name.value = ' Milch ';
        name.dispatchEvent(new Event('input', { bubbles: true }));

        fixture.detectChanges();
        button('Allergen speichern').click();

        const create = http.expectOne({ method: 'POST', url: '/api/allergens' });
        expect(create.request.body).toEqual({ name: 'Milch' });
        create.flush(milk);
        await settle();

        expect(root.querySelector('article h3')?.textContent?.trim()).toBe('Milch');
        expect(root.querySelector('.list-heading .count')?.textContent?.trim()).toBe('1');
        expect(root.querySelector('app-allergen-editor')).toBeNull();
    });

    // A 409 keeps the dialog open and the row visible until the server accepts the retry.
    it('displays the dependency conflict and removes the row after a successful retry', async () => {
        http.expectOne({ method: 'GET', url: '/api/allergens' }).flush([milk]);
        await settle();

        button('Löschen').click();
        fixture.detectChanges();

        const dialog = root.querySelector('dialog')!;
        button('Allergen löschen', dialog).click();

        http.expectOne({ method: 'DELETE', url: '/api/allergens/milk' }).flush(
            { detail: 'Allergen is still assigned to a product' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(dialog.open).toBe(true);
        expect(dialog.querySelector('[role="alert"]')?.textContent).toContain(
            'Dieses Allergen ist noch einem Produkt zugeordnet.',
        );
        expect(root.querySelector('article h3')?.textContent?.trim()).toBe('Milch');

        button('Allergen löschen', dialog).click();
        http.expectOne({ method: 'DELETE', url: '/api/allergens/milk' }).flush(null, {
            status: 204,
            statusText: 'No Content',
        });
        await settle();

        expect(dialog.open).toBe(false);
        expect(root.querySelector('article')).toBeNull();
    });
});
