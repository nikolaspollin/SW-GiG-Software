import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MenuResponse } from './api/menu-models';
import { MenuPage } from './menu-page';

const menu: MenuResponse = {
    id: 'menu-1',
    name: 'Abendkarte',
    lifecycleStatus: 'ACTIVE',
    servingDays: { regularDays: ['FRIDAY', 'MONDAY'] },
    servingTimeWindow: { startTime: '18:00:30', endTime: '02:00:00' },
};

// Keep the real API service, editor and dialog
// Generic CRUD edge cases live in ManagementPage tests.
describe('MenuPage integration', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<MenuPage>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [MenuPage],
            // The testing provider replaces HttpClient's backend, so no real server is contacted.
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(MenuPage);
        root = fixture.nativeElement;

        // Initial change detection runs ngOnInit and starts the GET request handled by load().
        fixture.detectChanges();

        // jsdom has no native modal behavior
        // Focus and modality remain covered by browser tests.
        const dialog = root.querySelector('dialog')!;

        Object.defineProperties(dialog, {
            showModal: { value: () => dialog.setAttribute('open', ''), configurable: true },
            close: { value: () => dialog.removeAttribute('open'), configurable: true },
        });
    });

    // Detect unexpected HTTP requests that were not matched by the test.
    afterEach(() => http.verify());

    // Wait for HTTP response handling and the dialog's render effect before inspecting the DOM.
    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    // Answer the initial list request and ensure management does not send a guest token.
    async function load(menus: MenuResponse[] = [menu]) {
        http.expectOne('/api/menus').flush(menus);
        await settle();
    }

    // Find a button on the page by its label.
    // Restrict the search to a dialog when its buttons share labels with the rest of the page.
    function button(label: string, scope: ParentNode = root): HTMLButtonElement {
        const found = [...scope.querySelectorAll('button')].find(
            (item) => item.textContent?.trim() === label,
        );

        if (!found) throw new Error(`Missing button: ${label}`);

        return found;
    }

    // Notify Signal Forms through DOM events, as actual input fields do.
    function setValue(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;

        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
    }

    // Preserve menu-specific schedule formatting and read-only presentation for archived entries.
    it('shows weekly and fixed dates, precise overnight times and archived menus', async () => {
        await load([
            menu,
            {
                ...menu,
                id: 'archived',
                name: 'Weihnachtskarte',
                lifecycleStatus: 'ARCHIVED',
                servingDays: { fixedDates: ['2026-12-25', '2026-12-24'] },
            },
        ]);

        const [active, archived] = root.querySelectorAll('article');
        expect(active.querySelector('h3')?.textContent).toBe('Abendkarte');
        expect(active.textContent).toContain('Montag, Freitag');
        expect(active.textContent).toContain('18:00:30');
        expect(active.textContent).toContain('02:00 Uhr');
        expect(active.textContent).toContain('bis zum Folgetag');
        expect(archived.textContent).toContain('24.12.2026, 25.12.2026');
        expect(archived.querySelector('.badge')?.textContent).toBe('Archiviert');
        expect(archived.querySelector('button')).toBeNull();
    });

    // Check feature wiring: edit through the real form, show overlap feedback, save and archive.
    it('connects the menu editor and dialog to the API and displays concrete success messages', async () => {
        await load();

        // Load menu into editor
        button('Bearbeiten').click();
        http.expectOne('/api/menus/menu-1').flush(menu);
        await settle();

        // Rename menu
        setValue('#menu-name', 'Meine Abendkarte');
        button('Menü speichern').click();
        const update = http.expectOne('/api/menus/menu-1');

        expect(update.request.method).toBe('PUT');
        expect(update.request.body.name).toBe('Meine Abendkarte');

        // Mock backend conflict
        update.flush(
            { detail: 'Menu serving time window overlaps an existing menu' },
            { status: 409, statusText: 'Conflict' },
        );

        await settle();
        expect(root.querySelector('app-menu-editor [role=alert]')?.textContent).toContain(
            'überschneidet',
        );
        expect(root.querySelector<HTMLInputElement>('#menu-name')?.value).toBe('Meine Abendkarte');

        // Saving as a draft resolves the menu-specific conflict without reopening the editor.
        setValue('#menu-status', 'DRAFT');
        button('Menü speichern').click();
        const retry = http.expectOne('/api/menus/menu-1');
        expect(retry.request.body.lifecycleStatus).toBe('DRAFT');

        retry.flush({ ...retry.request.body, id: menu.id });

        // Now menu saving worked
        await settle();
        expect(root.querySelector('app-menu-editor')).toBeNull();
        expect(root.querySelector('[role=status]')?.textContent?.trim()).toBe(
            'Das Menü „Meine Abendkarte“ wurde gespeichert.',
        );

        // Trigger delete dialog
        button('Löschen').click();
        fixture.detectChanges();
        await fixture.whenStable();

        const dialog = root.querySelector('dialog')!;
        expect(dialog.open).toBe(true);

        button('Menü löschen', dialog).click();
        const deletion = http.expectOne('/api/menus/menu-1');
        expect(deletion.request.method).toBe('DELETE');

        // Mock successful backend deletion
        deletion.flush(null, { status: 204, statusText: 'No Content' });
        await settle();

        expect(dialog.open).toBe(false);
        expect(root.querySelector('article .badge')?.textContent).toBe('Archiviert');
        expect(root.querySelector('article button')).toBeNull();
        expect(root.querySelector('[role=status]')?.textContent?.trim()).toBe(
            'Das Menü „Meine Abendkarte“ wurde gelöscht und als archiviert gekennzeichnet.',
        );
    });

    // A follow-up GET can fail after commit. Retrying must only reload data.
    it('can retry loading after a successful assignment', async () => {
        await load();

        const category = {
            id: 'category-1',
            displayName: 'Getränke',
            internalName: 'drinks',
            lifecycleStatus: 'ACTIVE',
        };
        const url = '/api/menus/menu-1/categories';

        // Trigger assignment editor
        button('Zuordnungen verwalten').click();
        // Mock no existing assignments
        http.expectOne({ method: 'GET', url }).flush([]);
        http.expectOne('/api/categories').flush([category]);
        await settle();

        // Select only available category & send api call
        const editor = root.querySelector('app-menu-category-editor')!;
        editor.querySelector<HTMLInputElement>('input[type=checkbox]')!.click();
        fixture.detectChanges();
        button('Kategorien hinzufügen', editor).click();

        // Mock successful assignment response from backend
        const saved = { id: 'assignment-1', category, displayOrder: 1, servingTimeWindow: null };
        http.expectOne({ method: 'POST', url }).flush([saved], {
            status: 201,
            statusText: 'Created',
        });

        // Mock internal server error on menu's get assignments request
        const refresh = await vi.waitFor(() => http.expectOne({ method: 'GET', url }));
        refresh.flush({}, { status: 500, statusText: 'Server Error' });
        await settle();

        // Assignment worked, but reloading assignments didn't
        expect(root.querySelector('[role=status]')?.textContent).toContain('wurden zugeordnet');
        expect(editor.querySelector('[role=alert]')?.textContent).toContain('nicht geladen');

        button('Erneut versuchen', editor).click();
        http.expectOne({ method: 'GET', url }).flush([saved]);
        http.expectOne('/api/categories').flush([category]);
        await settle();

        expect(editor.querySelector('.assignment-list')?.textContent).toContain('Getränke');
        expect(editor.querySelector('form')).toBeNull();
    });
});
