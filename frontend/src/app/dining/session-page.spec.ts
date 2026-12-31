import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
    REFRESH_INTERVAL_MS,
    type AccessToken,
    type DiningSession,
    type Page,
    type RoomOption,
    type TableOption,
} from './dining-api';
import { SessionPage } from './session-page';

const hall: RoomOption = { id: 'room-1', name: 'Saal', active: true };
const t1: TableOption = { id: 'table-1', roomName: 'Saal', label: 'T1', capacity: 4 };
const t2: TableOption = { id: 'table-2', roomName: 'Saal', label: 'T2', capacity: 2 };
const open: DiningSession = {
    id: 'session-1',
    tableId: 'table-1',
    tableLabel: 'T1',
    roomId: 'room-1',
    roomName: 'Saal',
    tableCapacity: 4,
    guestCount: 3,
    status: 'OPEN',
    openedAt: '2026-12-20T18:30:00Z',
    endedAt: null,
    version: 0,
};

const token: AccessToken = {
    id: 'token-1',
    sessionId: 'session-1',
    tableId: 'table-1',
    tableLabel: 'T1',
    roomId: 'room-1',
    roomName: 'Saal',
    state: 'ACTIVE',
    link: 'http://localhost:4200/menu#access=secret',
    createdAt: '2026-12-20T18:30:00Z',
    revokedAt: null,
};

function page<T>(content: T[], number = 0, totalPages = 1): Page<T> {
    return { content, page: { number, totalPages, totalElements: content.length } };
}

// Keeps the real API service, editor and dialog; only HTTP is mocked.
describe('SessionPage', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<SessionPage>;
    let root: HTMLElement;

    beforeEach(() => {
        // Only the auto refresh uses an interval; tests trigger it themselves.
        vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        TestBed.configureTestingModule({
            imports: [SessionPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(SessionPage);
        root = fixture.nativeElement;
        fixture.detectChanges();

        // jsdom has no native modal behavior; focus and modality remain covered by browser tests.
        const dialog = root.querySelector('dialog')!;
        Object.defineProperties(dialog, {
            showModal: { value: () => dialog.setAttribute('open', ''), configurable: true },
            close: { value: () => dialog.removeAttribute('open'), configurable: true },
        });
    });

    afterEach(() => {
        vi.useRealTimers();
        http.verify();
    });

    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    async function answerReload(sessions: Page<DiningSession>, query = 'page=0&status=OPEN') {
        flushReload(await requestsOfReload(query), sessions);
        await settle();
    }

    function requestsOfReload(query = 'page=0&status=OPEN') {
        return vi.waitFor(() => [
            http.expectOne('/api/rooms'),
            http.expectOne('/api/tables?active=true&size=50'),
            http.expectOne(`/api/dining-sessions?${query}`),
        ]);
    }

    // Answers the reload without waiting for the page, for flows that send another request right after it.
    function flushReload(
        [rooms, tables, list]: ReturnType<HttpTestingController['expectOne']>[],
        sessions: Page<DiningSession>,
    ) {
        rooms.flush([hall]);
        tables.flush(page([t1, t2]));
        list.flush(sessions);
    }

    function button(label: string, scope: ParentNode = root): HTMLButtonElement {
        const found = [...scope.querySelectorAll('button')].find(
            (item) =>
                item.textContent?.trim() === label || item.getAttribute('aria-label') === label,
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

    function submit(label: string) {
        root.querySelector(`form[aria-label="${label}"]`)!.dispatchEvent(
            new Event('submit', { cancelable: true }),
        );
    }

    it('shows the open sessions with table, room and guests', async () => {
        await answerReload(page([open]));

        const card = root.querySelector('article')!;
        expect(card.textContent).toContain('T1 · Saal');
        expect(card.textContent).toContain('Offen');
        expect(card.textContent).toContain('3 von 4 Plätzen');
    });

    it('filters by room, status and date and keeps the filters while paging', async () => {
        await answerReload(page([open], 0, 2));

        setValue('#session-filter-room', 'room-1');
        setValue('#session-filter-status', 'CLOSED');
        setValue('#session-filter-date', '2026-12-20');
        root.querySelector('form.filters')!.dispatchEvent(
            new Event('submit', { cancelable: true }),
        );
        const query = 'roomId=room-1&status=CLOSED&date=2026-12-20';
        const first = await vi.waitFor(() =>
            http.expectOne(`/api/dining-sessions?page=0&${query}`),
        );
        first.flush(page([{ ...open, status: 'CLOSED' }], 0, 2));
        await settle();

        button('Weiter').click();
        const second = await vi.waitFor(() =>
            http.expectOne(`/api/dining-sessions?page=1&${query}`),
        );
        second.flush(page([{ ...open, status: 'CLOSED' }], 1, 2));
        await settle();
        expect(root.textContent).toContain('Seite 2 von 2');
    });

    it('seats guests at a table and limits them to its seats', async () => {
        await answerReload(page([]));

        button('Gäste platzieren').click();
        fixture.detectChanges();
        setValue('#session-table', 'table-2');
        setValue('#session-guests', '3');
        expect(root.querySelector('app-session-editor')?.textContent).toContain(
            'Gib 1 bis 2 Gäste ein.',
        );

        setValue('#session-guests', '2');
        submit('Sitzungsdaten');
        const create = await vi.waitFor(() => http.expectOne('/api/dining-sessions'));
        expect(create.request.method).toBe('POST');
        expect(create.request.body).toEqual({ tableId: 'table-2', guestCount: 2 });
        create.flush({
            ...open,
            id: 'session-2',
            tableId: 'table-2',
            tableLabel: 'T2',
            guestCount: 2,
        });

        flushReload(
            await requestsOfReload(),
            page([open, { ...open, id: 'session-2', tableId: 'table-2', tableLabel: 'T2' }]),
        );
        // The new visit's code is shown at once, because the guests need it to order.
        const current = await vi.waitFor(() =>
            http.expectOne('/api/dining-sessions/session-2/access-token'),
        );
        current.flush({ ...token, id: 'token-2', sessionId: 'session-2' });
        await settle();
        expect(root.querySelector('[role="status"]')?.textContent).toContain('Sitzung eröffnet.');
        expect(root.querySelectorAll('img')).toHaveLength(1);
        expect(root.querySelector('img')?.getAttribute('src')).toBe(
            '/api/access-tokens/token-2/qr',
        );
        expect(root.querySelector('img')?.getAttribute('alt')).toBe('QR-Code für T2 in Saal');
    });

    it('shows a new visit and its code even if the filters or the page would hide it', async () => {
        await answerReload(page([open]));
        setValue('#session-filter-room', 'room-1');
        setValue('#session-filter-status', 'CLOSED');
        setValue('#session-filter-date', '2026-12-19');
        root.querySelector('form.filters')!.dispatchEvent(
            new Event('submit', { cancelable: true }),
        );
        const filtered = await vi.waitFor(() =>
            http.expectOne(
                '/api/dining-sessions?page=0&roomId=room-1&status=CLOSED&date=2026-12-19',
            ),
        );
        filtered.flush(page([{ ...open, id: 'old', status: 'CLOSED' }], 1, 2));
        await settle();

        button('Gäste platzieren').click();
        fixture.detectChanges();
        setValue('#session-table', 'table-1');
        submit('Sitzungsdaten');
        const create = await vi.waitFor(() => http.expectOne('/api/dining-sessions'));
        create.flush(open);
        flushReload(await requestsOfReload('page=0&roomId=room-1&status=OPEN'), page([open]));
        const current = await vi.waitFor(() =>
            http.expectOne('/api/dining-sessions/session-1/access-token'),
        );
        current.flush(token);
        await settle();

        expect(root.querySelectorAll('.qr-code img')).toHaveLength(1);
        // The filter fields show what the list now contains; the room still fits the new visit.
        expect(root.querySelector<HTMLSelectElement>('#session-filter-status')!.value).toBe('OPEN');
        expect(root.querySelector<HTMLSelectElement>('#session-filter-room')!.value).toBe('room-1');
        expect(root.querySelector<HTMLInputElement>('#session-filter-date')!.value).toBe('');
    });

    it('shows the QR code of a visit on request and replaces it with a new one', async () => {
        await answerReload(page([open]));
        expect(root.querySelector('img')).toBeNull();

        button('QR-Code anzeigen: T1').click();
        const current = await vi.waitFor(() =>
            http.expectOne('/api/dining-sessions/session-1/access-token'),
        );
        current.flush(token);
        await settle();
        expect(root.querySelector('img')?.getAttribute('src')).toBe(
            '/api/access-tokens/token-1/qr',
        );
        expect(root.querySelector('.qr-code a')?.getAttribute('href')).toBe(token.link);

        button('Neuer QR-Code für T1').click();
        const issue = await vi.waitFor(() =>
            http.expectOne('/api/dining-sessions/session-1/access-tokens'),
        );
        expect(issue.request.method).toBe('POST');
        issue.flush({ ...token, id: 'token-2' });
        await settle();
        expect(root.querySelector('img')?.getAttribute('src')).toBe(
            '/api/access-tokens/token-2/qr',
        );
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Der bisherige gilt nicht mehr.',
        );

        button('QR-Code ausblenden: T1').click();
        fixture.detectChanges();
        expect(root.querySelector('img')).toBeNull();
    });

    it('offers a new code when the visit has no valid one any more', async () => {
        await answerReload(page([open]));

        button('QR-Code anzeigen: T1').click();
        const current = await vi.waitFor(() =>
            http.expectOne('/api/dining-sessions/session-1/access-token'),
        );
        current.flush(
            { detail: 'Die Sitzung hat gerade keinen gültigen QR-Code. Erzeuge einen neuen.' },
            { status: 404, statusText: 'Not Found' },
        );
        await settle();
        expect(root.querySelector('.qr-code [role="alert"]')?.textContent).toContain(
            'Erzeuge einen neuen.',
        );
        expect(button('Neuer QR-Code für T1').disabled).toBe(false);
    });

    it('shows the backend message when the table is already taken', async () => {
        await answerReload(page([open]));

        button('Gäste platzieren').click();
        fixture.detectChanges();
        setValue('#session-table', 'table-1');
        submit('Sitzungsdaten');
        const create = await vi.waitFor(() => http.expectOne('/api/dining-sessions'));
        create.flush(
            { detail: 'Am Tisch läuft schon eine Sitzung.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(root.querySelector('app-session-editor [role="alert"]')?.textContent).toContain(
            'Am Tisch läuft schon eine Sitzung.',
        );
    });

    it('changes the guest count of an open session', async () => {
        await answerReload(page([open]));

        button('Gäste ändern: T1').click();
        // The form starts from the current state, not from the list that may be a few seconds old.
        const current = await vi.waitFor(() => http.expectOne('/api/dining-sessions/session-1'));
        expect(current.request.method).toBe('GET');
        current.flush({ ...open, version: 2 });
        await settle();
        expect(root.querySelector('#session-table')).toBeNull();
        setValue('#session-guests', '4');
        submit('Sitzungsdaten');
        const update = await vi.waitFor(() => http.expectOne('/api/dining-sessions/session-1'));
        expect(update.request.method).toBe('PUT');
        expect(update.request.body).toEqual({ version: 2, guestCount: 4 });
        update.flush(
            { detail: 'Die Sitzung wurde gerade von jemand anderem geändert. Bitte neu laden.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();
        expect(root.querySelector('app-session-editor [role="alert"]')?.textContent).toContain(
            'von jemand anderem geändert',
        );

        submit('Sitzungsdaten');
        const retry = await vi.waitFor(() => http.expectOne('/api/dining-sessions/session-1'));
        retry.flush({ ...open, guestCount: 4, version: 3 });

        await answerReload(page([{ ...open, guestCount: 4 }]));
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Gästezahl gespeichert.',
        );
    });

    it('loads the last remaining page when closing a visit empties the current one', async () => {
        await answerReload(page([open], 0, 2));
        button('Weiter').click();
        http.expectOne('/api/dining-sessions?page=1&status=OPEN').flush(page([open], 1, 2));
        await settle();

        button('Sitzung an T1 schließen').click();
        fixture.detectChanges();
        button('Schließen', root.querySelector('dialog')!).click();
        const end = await vi.waitFor(() =>
            http.expectOne('/api/dining-sessions/session-1/status'),
        );
        end.flush({ ...open, status: 'CLOSED' });

        flushReload(await requestsOfReload('page=1&status=OPEN'), page([], 1, 1));
        const lastPage = await vi.waitFor(() =>
            http.expectOne('/api/dining-sessions?page=0&status=OPEN'),
        );
        lastPage.flush(page([{ ...open, id: 'session-2', tableLabel: 'T2' }]));
        await settle();
        expect(root.querySelector('article')?.textContent).toContain('T2 · Saal');
    });

    it('keeps the form for new guests open when another visit is closed', async () => {
        await answerReload(page([open]));
        button('Gäste platzieren').click();
        fixture.detectChanges();

        button('Sitzung an T1 schließen').click();
        fixture.detectChanges();
        button('Schließen', root.querySelector('dialog')!).click();
        const end = await vi.waitFor(() =>
            http.expectOne('/api/dining-sessions/session-1/status'),
        );
        end.flush({ ...open, status: 'CLOSED' });
        await answerReload(page([]));
        expect(root.querySelector('app-session-editor')).not.toBeNull();
    });

    it('closes and cancels sessions only after confirmation', async () => {
        await answerReload(page([open]));

        button('Sitzung an T1 stornieren').click();
        fixture.detectChanges();
        const dialog = root.querySelector('dialog')!;
        expect(dialog.textContent).toContain('Sitzung stornieren?');
        button('Abbrechen', dialog).click();
        fixture.detectChanges();
        expect(dialog.hasAttribute('open')).toBe(false);

        button('Sitzung an T1 schließen').click();
        fixture.detectChanges();
        expect(dialog.textContent).toContain('Der Tisch wird wieder frei.');
        button('Schließen', dialog).click();
        const end = await vi.waitFor(() => http.expectOne('/api/dining-sessions/session-1/status'));
        expect(end.request.body).toEqual({ status: 'CLOSED' });
        end.flush({ ...open, status: 'CLOSED' });

        await answerReload(page([]));
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Die Sitzung an T1 wurde geschlossen. Du findest sie unter Status „Geschlossen“.',
        );
    });

    describe('auto refresh', () => {
        const listUrl = '/api/dining-sessions?page=0&status=OPEN';
        const tokenUrl = '/api/dining-sessions/session-1/access-token';

        async function showQr() {
            await answerReload(page([open]));
            button('QR-Code anzeigen: T1').click();
            (await vi.waitFor(() => http.expectOne(tokenUrl))).flush(token);
            await settle();
        }

        it('replaces the shown code when a manager renewed it', async () => {
            await showQr();

            vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
            http.expectOne(listUrl).flush(page([open]));
            const current = await vi.waitFor(() => http.expectOne(tokenUrl));
            current.flush({ ...token, id: 'token-2' });

            await vi.waitFor(() => {
                fixture.detectChanges();
                expect(root.querySelector('img')?.getAttribute('src')).toBe(
                    '/api/access-tokens/token-2/qr',
                );
            });
            expect(root.querySelector('[role="status"]')?.textContent).toContain(
                'Zeige den Gästen den neuen Code.',
            );
        });

        it('removes the shown code when a manager revoked it', async () => {
            await showQr();

            vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
            http.expectOne(listUrl).flush(page([open]));
            const current = await vi.waitFor(() => http.expectOne(tokenUrl));
            current.flush(
                { detail: 'Die Sitzung hat gerade keinen gültigen QR-Code.' },
                { status: 404, statusText: 'Not Found' },
            );

            await vi.waitFor(() => {
                fixture.detectChanges();
                expect(root.querySelector('.qr-code [role="alert"]')?.textContent).toContain(
                    'keinen gültigen QR-Code',
                );
            });
            expect(root.querySelector('img')).toBeNull();
        });

        it('ignores an answer that was requested before a user action', async () => {
            await showQr();

            vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
            http.expectOne(listUrl).flush(page([open]));
            const outdated = await vi.waitFor(() => http.expectOne(tokenUrl));
            button('Neuer QR-Code für T1').click();
            http.expectOne('/api/dining-sessions/session-1/access-tokens').flush({
                ...token,
                id: 'token-2',
            });
            outdated.flush(token);
            await settle();

            expect(root.querySelector('img')?.getAttribute('src')).toBe(
                '/api/access-tokens/token-2/qr',
            );
        });

        it('reports a failed refresh and recovers with the next one', async () => {
            await answerReload(page([open]));

            vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
            http.expectOne(listUrl).error(new ProgressEvent('error'));
            await vi.waitFor(() => {
                fixture.detectChanges();
                expect(root.querySelector('[role="alert"]')?.textContent).toContain(
                    'Der Server ist nicht erreichbar.',
                );
            });

            vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
            http.expectOne(listUrl).flush(page([]));
            await vi.waitFor(() => {
                fixture.detectChanges();
                expect(root.querySelector('[role="alert"]')).toBeNull();
            });
            expect(root.textContent).toContain('Keine Sitzungen gefunden.');
        });
    });
});
