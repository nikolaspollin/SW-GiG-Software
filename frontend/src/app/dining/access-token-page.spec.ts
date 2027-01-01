import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AccessTokenPage } from './access-token-page';
import { REFRESH_INTERVAL_MS, type AccessToken, type Page, type RoomOption } from './dining-api';

const hall: RoomOption = { id: 'room-1', name: 'Saal', active: true };
const active: AccessToken = {
    id: 'token-1',
    sessionId: 'session-1',
    tableId: 'table-1',
    tableLabel: 'T1',
    roomId: 'room-1',
    roomName: 'Saal',
    state: 'ACTIVE',
    link: 'http://localhost:4200/menu#access=secret',
    createdAt: '2026-12-20T10:00:00Z',
    revokedAt: null,
};

function page<T>(content: T[], number = 0, totalPages = 1): Page<T> {
    return { content, page: { number, totalPages, totalElements: content.length } };
}

// Keeps the real API service and dialog; only HTTP is mocked.
describe('AccessTokenPage', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<AccessTokenPage>;
    let root: HTMLElement;

    beforeEach(() => {
        // Only the auto refresh uses an interval; tests trigger it themselves.
        vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        TestBed.configureTestingModule({
            imports: [AccessTokenPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(AccessTokenPage);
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

    async function answerReload(tokens: Page<AccessToken>, query = 'page=0&active=true') {
        const [rooms, list] = await vi.waitFor(() => [
            http.expectOne('/api/rooms'),
            http.expectOne(`/api/access-tokens?${query}`),
        ]);
        rooms.flush([hall]);
        list.flush(tokens);
        await settle();
    }

    function button(label: string, scope: ParentNode = root): HTMLButtonElement {
        const found = [...scope.querySelectorAll('button')].find(
            (item) =>
                item.textContent?.trim() === label || item.getAttribute('aria-label') === label,
        );
        if (!found) throw new Error(`Missing button: ${label}`);
        return found;
    }

    it('shows valid codes and the QR image only on request', async () => {
        await answerReload(
            page([
                active,
                { ...active, id: 'token-0', state: 'REVOKED', link: null },
                { ...active, id: 'token-9', state: 'EXPIRED', link: null },
            ]),
        );

        const cards = root.querySelectorAll('article');
        expect(cards[0].textContent).toContain('T1 · Saal');
        expect(cards[0].textContent).toContain('Gültig');
        expect(cards[1].textContent).toContain('Widerrufen');
        expect(cards[2].textContent).toContain('Besuch beendet');
        expect(root.textContent).not.toContain('Neuer QR-Code');
        expect(cards[1].querySelector('button')).toBeNull();
        expect(root.querySelector('img')).toBeNull();

        button('QR-Code anzeigen: T1').click();
        fixture.detectChanges();
        expect(root.querySelector('img')?.getAttribute('src')).toBe(
            '/api/access-tokens/token-1/qr',
        );
        expect(root.querySelector('img')?.getAttribute('alt')).toBe('QR-Code für T1 in Saal');
        expect(root.querySelector('.qr-code a')?.getAttribute('href')).toBe(active.link);
    });

    it('rotates a code after confirmation', async () => {
        await answerReload(page([active]));

        button('QR-Code von T1 erneuern').click();
        fixture.detectChanges();
        const dialog = root.querySelector('dialog')!;
        expect(dialog.textContent).toContain(
            'Der alte Code von T1 (Saal) funktioniert sofort nicht mehr.',
        );
        button('Erneuern', dialog).click();

        const rotate = await vi.waitFor(() =>
            http.expectOne('/api/access-tokens/token-1/rotation'),
        );
        expect(rotate.request.method).toBe('POST');
        rotate.flush({ ...active, id: 'token-2' });

        await answerReload(page([{ ...active, id: 'token-2' }]));
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Der QR-Code von T1 wurde erneuert.',
        );
        expect(root.querySelector('img')?.getAttribute('src')).toBe(
            '/api/access-tokens/token-2/qr',
        );
    });

    it('revokes a code after confirmation and shows backend errors in the dialog', async () => {
        await answerReload(page([active]));

        button('QR-Code von T1 widerrufen').click();
        fixture.detectChanges();
        const dialog = root.querySelector('dialog')!;
        button('Widerrufen', dialog).click();
        const failed = await vi.waitFor(() => http.expectOne('/api/access-tokens/token-1'));
        failed.flush(
            { detail: 'Der QR-Code wurde nicht gefunden.' },
            { status: 404, statusText: 'Not Found' },
        );
        await settle();
        expect(dialog.textContent).toContain('Der QR-Code wurde nicht gefunden.');

        button('Widerrufen', dialog).click();
        const revoke = await vi.waitFor(() => http.expectOne('/api/access-tokens/token-1'));
        expect(revoke.request.method).toBe('DELETE');
        revoke.flush(null);

        await answerReload(page([]));
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Der QR-Code von T1 wurde widerrufen.',
        );
    });

    it('loads the last remaining page when revoking a code empties the current one', async () => {
        await answerReload(page([active], 0, 2));
        button('Weiter').click();
        http.expectOne('/api/access-tokens?page=1&active=true').flush(page([active], 1, 2));
        await settle();

        button('QR-Code von T1 widerrufen').click();
        fixture.detectChanges();
        button('Widerrufen', root.querySelector('dialog')!).click();
        const revoke = await vi.waitFor(() => http.expectOne('/api/access-tokens/token-1'));
        revoke.flush(null);

        const [rooms, gone] = await vi.waitFor(() => [
            http.expectOne('/api/rooms'),
            http.expectOne('/api/access-tokens?page=1&active=true'),
        ]);
        rooms.flush([hall]);
        gone.flush(page([], 1, 1));
        const lastPage = await vi.waitFor(() =>
            http.expectOne('/api/access-tokens?page=0&active=true'),
        );
        lastPage.flush(page([{ ...active, id: 'token-2', tableLabel: 'T2' }]));
        await settle();
        expect(root.querySelector('article')?.textContent).toContain('T2 · Saal');
    });

    it('shows codes the service renewed without a manual reload', async () => {
        await answerReload(page([active]));
        button('QR-Code anzeigen: T1').click();
        fixture.detectChanges();

        vi.advanceTimersByTime(REFRESH_INTERVAL_MS);
        http.expectOne('/api/access-tokens?page=0&active=true').flush(
            page([{ ...active, id: 'token-2' }]),
        );

        // The replaced image disappears; the new one is again shown only on request.
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(root.querySelector('img')).toBeNull();
        });
        button('QR-Code anzeigen: T1').click();
        fixture.detectChanges();
        expect(root.querySelector('img')?.getAttribute('src')).toBe(
            '/api/access-tokens/token-2/qr',
        );
    });
});
