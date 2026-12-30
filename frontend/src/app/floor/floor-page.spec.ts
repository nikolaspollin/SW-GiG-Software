import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { DiningTable, Room, TablePage } from './floor-api';
import { FloorPage } from './floor-page';

const hall: Room = { id: 'room-1', name: 'Saal', description: 'Hauptraum', active: true, activeTables: 2, version: 0 };
const terrace: Room = { id: 'room-2', name: 'Terrasse', description: null, active: true, activeTables: 0, version: 0 };
const t1: DiningTable = { id: 'table-1', roomId: 'room-1', roomName: 'Saal', label: 'T1', capacity: 4, active: true, version: 0 };

function page(content: DiningTable[], number = 0, totalPages = 1): TablePage {
    return { content, page: { number, totalPages, totalElements: content.length } };
}

// Keeps the real API service, editors and dialog; only HTTP is mocked.
describe('FloorPage', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<FloorPage>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [FloorPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(FloorPage);
        root = fixture.nativeElement;
        fixture.detectChanges();

        // jsdom has no native modal behavior; focus and modality remain covered by browser tests.
        const dialog = root.querySelector('dialog')!;
        Object.defineProperties(dialog, {
            showModal: { value: () => dialog.setAttribute('open', ''), configurable: true },
            close: { value: () => dialog.removeAttribute('open'), configurable: true },
        });
    });

    afterEach(() => http.verify());

    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    async function answerReload(rooms: Room[], tables: TablePage, query = 'page=0') {
        const [roomRequest, tableRequest] = await vi.waitFor(() => [
            http.expectOne('/api/rooms'),
            http.expectOne(`/api/tables?${query}`),
        ]);
        roomRequest.flush(rooms);
        tableRequest.flush(tables);
        await settle();
    }

    async function answerTables(tables: TablePage, query: string) {
        const request = await vi.waitFor(() => http.expectOne(`/api/tables?${query}`));
        request.flush(tables);
        await settle();
    }

    function button(label: string, scope: ParentNode = root): HTMLButtonElement {
        const found = [...scope.querySelectorAll('button')].find(
            (item) => item.textContent?.trim() === label || item.getAttribute('aria-label') === label,
        );
        if (!found) throw new Error(`Missing button: ${label}`);
        return found;
    }

    function setValue(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
    }

    it('shows rooms with their active tables and the tables with their room', async () => {
        await answerReload([hall, { ...terrace, active: false }], page([t1]));

        const cards = root.querySelectorAll('article');
        expect(cards[0].textContent).toContain('Saal');
        expect(cards[0].textContent).toContain('2 aktive Tische');
        expect(cards[1].textContent).toContain('Stillgelegt');
        expect(cards[2].textContent).toContain('T1');
        expect(cards[2].textContent).toContain('Saal');
        expect(cards[2].textContent).toContain('4');
    });

    it('filters tables by room, minimum seats and status and keeps the filters while paging', async () => {
        await answerReload([hall, terrace], page([t1], 0, 2));

        button('Tische von Saal anzeigen').click();
        await answerTables(page([t1], 0, 2), 'page=0&roomId=room-1');

        setValue('#table-filter-capacity', '4');
        setValue('#table-filter-active', 'true');
        root.querySelector('form.filters')!.dispatchEvent(new Event('submit', { cancelable: true }));
        await answerTables(page([t1], 0, 2), 'page=0&roomId=room-1&minCapacity=4&active=true');

        button('Weiter').click();
        await answerTables(page([t1], 1, 2), 'page=1&roomId=room-1&minCapacity=4&active=true');
        expect(root.textContent).toContain('Seite 2 von 2');
    });

    it('creates a table in the chosen room and reloads both lists', async () => {
        await answerReload([hall, terrace], page([]));

        button('Neuer Tisch').click();
        fixture.detectChanges();
        setValue('#table-room', 'room-2');
        setValue('#table-label', ' A1 ');
        setValue('#table-capacity', '6');
        root.querySelector('form[aria-label="Tischdaten"]')!
            .dispatchEvent(new Event('submit', { cancelable: true }));

        const create = await vi.waitFor(() => http.expectOne('/api/rooms/room-2/tables'));
        expect(create.request.method).toBe('POST');
        expect(create.request.body).toEqual({ label: 'A1', capacity: 6, active: true });
        create.flush({ ...t1, id: 'table-2', roomId: 'room-2', roomName: 'Terrasse', label: 'A1' });

        await answerReload([hall, { ...terrace, activeTables: 1 }], page([t1]));
        expect(root.querySelector('[role="status"]')?.textContent).toContain('Tisch gespeichert.');
        expect(root.querySelector('app-table-editor')).toBeNull();
    });

    it('reloads a room before editing and sends its current version', async () => {
        await answerReload([hall], page([t1]));

        button('Saal bearbeiten').click();
        const current = await vi.waitFor(() => http.expectOne('/api/rooms/room-1'));
        expect(current.request.method).toBe('GET');
        current.flush({ ...hall, description: 'Aktuell', version: 3 });
        await settle();

        setValue('#room-name', 'Großer Saal');
        root.querySelector('form[aria-label="Raumdaten"]')!
            .dispatchEvent(new Event('submit', { cancelable: true }));
        const update = await vi.waitFor(() => http.expectOne('/api/rooms/room-1'));
        expect(update.request.method).toBe('PUT');
        expect(update.request.body).toEqual({
            name: 'Großer Saal',
            description: 'Aktuell',
            active: true,
            version: 3,
        });
        update.flush({ ...hall, name: 'Großer Saal', description: 'Aktuell', version: 4 });

        await answerReload([{ ...hall, name: 'Großer Saal', description: 'Aktuell', version: 4 }], page([t1]));
        expect(root.querySelector('[role="status"]')?.textContent).toContain('Raum gespeichert.');
    });

    it('sends the version when editing a table and keeps the editor on a conflict', async () => {
        await answerReload([hall], page([t1]));

        button('T1 in Saal bearbeiten').click();
        const current = await vi.waitFor(() => http.expectOne('/api/rooms/room-1/tables/table-1'));
        expect(current.request.method).toBe('GET');
        current.flush({ ...t1, version: 2 });
        await settle();

        setValue('#table-capacity', '6');
        root.querySelector('form[aria-label="Tischdaten"]')!
            .dispatchEvent(new Event('submit', { cancelable: true }));
        const update = await vi.waitFor(() => http.expectOne('/api/rooms/room-1/tables/table-1'));
        expect(update.request.method).toBe('PUT');
        expect(update.request.body).toEqual({ label: 'T1', capacity: 6, active: true, version: 2 });
        update.flush(
            { detail: 'Der Eintrag wurde gerade von jemand anderem geändert. Bitte neu laden.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(root.querySelector('app-table-editor [role="alert"]')?.textContent).toContain(
            'von jemand anderem geändert',
        );
    });

    it('shows the backend message for a duplicate label in the form', async () => {
        await answerReload([hall], page([t1]));

        button('Neuer Tisch').click();
        fixture.detectChanges();
        setValue('#table-room', 'room-1');
        setValue('#table-label', 't1');
        root.querySelector('form[aria-label="Tischdaten"]')!
            .dispatchEvent(new Event('submit', { cancelable: true }));

        const create = await vi.waitFor(() => http.expectOne('/api/rooms/room-1/tables'));
        create.flush(
            { detail: 'In diesem Raum gibt es schon einen Tisch mit dieser Bezeichnung.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(root.querySelector('app-table-editor [role="alert"]')?.textContent).toContain(
            'schon einen Tisch mit dieser Bezeichnung',
        );
    });

    it('asks before retiring a room and shows why it is refused', async () => {
        await answerReload([hall], page([t1]));

        button('Saal stilllegen').click();
        fixture.detectChanges();
        const dialog = root.querySelector('dialog')!;
        expect(dialog.hasAttribute('open')).toBe(true);
        expect(dialog.textContent).toContain('Raum stilllegen?');

        button('Stilllegen', dialog).click();
        const retire = await vi.waitFor(() => http.expectOne('/api/rooms/room-1'));
        expect(retire.request.method).toBe('DELETE');
        retire.flush(
            { detail: 'Der Raum hat noch aktive Tische. Lege zuerst alle Tische des Raums still.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(dialog.hasAttribute('open')).toBe(true);
        expect(dialog.textContent).toContain('Lege zuerst alle Tische des Raums still.');
    });

    it('retires a table after confirmation and reloads', async () => {
        await answerReload([hall], page([t1]));

        button('T1 in Saal stilllegen').click();
        fixture.detectChanges();
        button('Stilllegen', root.querySelector('dialog')!).click();
        const retire = await vi.waitFor(() => http.expectOne('/api/rooms/room-1/tables/table-1'));
        expect(retire.request.method).toBe('DELETE');
        retire.flush(null);

        await answerReload([{ ...hall, activeTables: 1 }], page([{ ...t1, active: false }]));
        expect(root.querySelector('[role="status"]')?.textContent).toContain('„T1“ wurde stillgelegt.');
    });

    it('goes back to the last remaining page when the only table on a page disappears', async () => {
        const t51 = { ...t1, id: 'table-51', label: 'T51' };
        const t26 = { ...t1, id: 'table-26', label: 'T26' };
        await answerReload([hall], page([t1], 0, 3));
        setValue('#table-filter-active', 'true');
        root.querySelector('form.filters')!.dispatchEvent(new Event('submit', { cancelable: true }));
        await answerTables(page([t1], 0, 3), 'page=0&active=true');
        button('Weiter').click();
        await answerTables(page([t26], 1, 3), 'page=1&active=true');
        button('Weiter').click();
        await answerTables(page([t51], 2, 3), 'page=2&active=true');

        button('T51 in Saal stilllegen').click();
        fixture.detectChanges();
        button('Stilllegen', root.querySelector('dialog')!).click();
        (await vi.waitFor(() => http.expectOne('/api/rooms/room-1/tables/table-51'))).flush(null);

        // The third page is empty now, so the page loads the second one with the same filters.
        const [roomRequest, tableRequest] = await vi.waitFor(() => [
            http.expectOne('/api/rooms'),
            http.expectOne('/api/tables?page=2&active=true'),
        ]);
        roomRequest.flush([hall]);
        tableRequest.flush(page([], 2, 2));
        await answerTables(page([t26], 1, 2), 'page=1&active=true');

        expect(root.textContent).toContain('T26');
        expect(root.textContent).toContain('Seite 2 von 2');
        expect(root.textContent).not.toContain('Keine Tische gefunden.');
        expect(root.querySelector('[role="status"]')?.textContent).toContain('„T51“ wurde stillgelegt.');
    });
});
