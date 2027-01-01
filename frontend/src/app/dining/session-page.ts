import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
    afterNextRender,
    Component,
    computed,
    DestroyRef,
    ElementRef,
    inject,
    Injector,
    signal,
    viewChild,
    type OnInit,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField } from '@angular/forms/signals';
import { exhaustMap, filter, firstValueFrom, forkJoin, timer, type Observable } from 'rxjs';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import {
    DiningApi,
    diningErrorMessage,
    qrImageUrl,
    REFRESH_INTERVAL_MS,
    SESSION_STATUS_LABELS,
    type AccessToken,
    type DiningSession,
    type Page,
    type RoomOption,
    type SessionFilters,
    type TableOption,
} from './dining-api';
import { SessionEditor, type SessionSave } from './session-editor';

// Staff usually look for the tables that are currently taken.
const DEFAULT_FILTERS: SessionFilters = { roomId: '', status: 'OPEN', date: '' };

type EndRequest = { session: DiningSession; status: 'CLOSED' | 'CANCELLED' };

/** Service page to seat guests, show them the QR code of their visit, change the guest count and end the visit. */
@Component({
    selector: 'app-session-page',
    imports: [DatePipe, FormField, SessionEditor, DeleteDialog],
    templateUrl: './session-page.html',
    styleUrls: ['../shared/styles/management-page.css', './dining-page.css'],
})
export class SessionPage implements OnInit {
    private readonly api = inject(DiningApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly sessionEditor = viewChild(SessionEditor);
    private readonly openButton = viewChild.required<ElementRef<HTMLButtonElement>>('openButton');
    // Paging keeps the last submitted filters, not what is typed but not yet searched.
    private appliedFilters = DEFAULT_FILTERS;
    private editorTrigger: HTMLElement | null = null;
    private actionCount = 0;

    readonly statusLabels = SESSION_STATUS_LABELS;
    readonly qrImageUrl = qrImageUrl;
    readonly rooms = signal<RoomOption[]>([]);
    readonly tables = signal<TableOption[]>([]);
    readonly sessions = signal<Page<DiningSession> | null>(null);
    readonly editor = signal<{ session: DiningSession | null } | null>(null);
    readonly pendingEnd = signal<EndRequest | null>(null);
    // Only one QR code at a time: it is meant for the guests at one table, not for the whole room to see.
    readonly shownQr = signal<{ sessionId: string; token: AccessToken | null } | null>(null);
    readonly qrError = signal('');
    readonly busy = signal(false);
    readonly error = signal('');
    readonly refreshError = signal('');
    readonly endError = signal('');
    readonly message = signal('');

    readonly filters = signal<SessionFilters>(DEFAULT_FILTERS);
    readonly filterForm = form(this.filters);

    readonly endTitle = computed(() =>
        this.pendingEnd()?.status === 'CANCELLED' ? 'Sitzung stornieren?' : 'Sitzung schließen?',
    );
    readonly endDescription = computed(() => {
        const pending = this.pendingEnd();
        if (!pending) return '';
        const table = `${pending.session.tableLabel} (${pending.session.roomName})`;
        return pending.status === 'CANCELLED'
            ? `Die Sitzung an ${table} wurde versehentlich eröffnet und wird storniert.`
            : `Die Gäste an ${table} sind gegangen. Der Tisch wird wieder frei.`;
    });
    readonly endLabel = computed(() =>
        this.pendingEnd()?.status === 'CANCELLED' ? 'Stornieren' : 'Schließen',
    );

    ngOnInit() {
        void this.reload(0);
        this.startAutoRefresh();
    }

    refresh() {
        void this.reload(this.sessions()?.page.number ?? 0);
    }

    search(event: Event) {
        event.preventDefault();
        void this.loadSessions(0, this.filters());
    }

    async loadSessions(page = 0, filters = this.appliedFilters) {
        await this.run(
            this.api.searchSessions(filters, page),
            (result) => {
                this.appliedFilters = filters;
                this.sessions.set(result);
            },
            'Die Sitzungen konnten nicht geladen werden.',
        );
    }

    openSession(event: Event) {
        this.openEditor(null, event.currentTarget as HTMLElement);
    }

    async editSession(session: DiningSession, event: Event) {
        const trigger = event.currentTarget as HTMLElement;
        // Reload the session so the form starts from the current guest count and version.
        await this.run(
            this.api.getSession(session.id),
            (current) => this.openEditor(current, trigger),
            'Die Sitzung konnte nicht geladen werden.',
        );
    }

    closeEditor() {
        this.editor.set(null);
        this.error.set('');
        this.restoreFocus(this.editorTrigger);
    }

    async save({ tableId, guestCount }: SessionSave) {
        const session = this.editor()?.session;
        const request = session
            ? this.api.changeGuestCount(session.id, session.version, guestCount)
            : this.api.openSession(tableId, guestCount);
        let opened: DiningSession | null = null;
        const saved = await this.run(
            request,
            (result) => {
                if (!session) opened = result;
                this.editor.set(null);
            },
            'Die Sitzung konnte nicht gespeichert werden.',
        );
        if (saved) {
            if (opened) this.showNewestOpenSessions(opened);
            await this.reload(opened ? 0 : (this.sessions()?.page.number ?? 0));
            // A new visit starts with showing its code, because the guests need it to order.
            if (opened) await this.loadQr(opened);
            if (!this.destroyRef.destroyed) {
                this.message.set(
                    session
                        ? 'Gästezahl gespeichert.'
                        : 'Sitzung eröffnet. Zeige den Gästen jetzt ihren QR-Code.',
                );
                this.restoreFocus(this.editorTrigger);
            }
        }
    }

    async toggleQr(session: DiningSession) {
        if (this.shownQr()?.sessionId === session.id) {
            this.shownQr.set(null);
            return;
        }
        await this.loadQr(session);
    }

    // Replaces a code that was photographed or revoked; the old one stops working at once.
    async renewQr(session: DiningSession) {
        const done = await this.run(
            this.api.issueToken(session.id),
            (token) => this.shownQr.set({ sessionId: session.id, token }),
            'Der QR-Code konnte nicht erneuert werden.',
            this.qrError,
        );
        if (done)
            this.message.set(
                `Neuer QR-Code für ${session.tableLabel}. Der bisherige gilt nicht mehr.`,
            );
    }

    requestEnd(request: EndRequest) {
        if (this.busy()) return;
        this.endError.set('');
        this.pendingEnd.set(request);
    }

    cancelEnd() {
        if (this.busy()) return;
        this.pendingEnd.set(null);
        this.endError.set('');
    }

    async confirmEnd() {
        const pending = this.pendingEnd();
        if (!pending) return;
        const done = await this.run(
            this.api.endSession(pending.session.id, pending.status),
            () => this.pendingEnd.set(null),
            'Die Sitzung konnte nicht beendet werden.',
            this.endError,
        );
        if (done) {
            if (this.editor()?.session?.id === pending.session.id) this.editor.set(null);
            if (this.shownQr()?.sessionId === pending.session.id) this.shownQr.set(null);
            await this.reload(this.sessions()?.page.number ?? 0);
            if (!this.destroyRef.destroyed) {
                const verb = pending.status === 'CANCELLED' ? 'storniert' : 'geschlossen';
                // The list usually shows open sessions only, so say where the ended one went.
                this.message.set(
                    `Die Sitzung an ${pending.session.tableLabel} wurde ${verb}. ` +
                        `Du findest sie unter Status „${SESSION_STATUS_LABELS[pending.status]}“.`,
                );
                this.restoreFocus(null);
            }
        }
    }

    // Other filters could hide the new visit and with it the QR code the guests need now.
    private showNewestOpenSessions({ roomId }: DiningSession) {
        const keepsRoom = this.appliedFilters.roomId === roomId;
        this.appliedFilters = { ...DEFAULT_FILTERS, roomId: keepsRoom ? roomId : '' };
        this.filters.set(this.appliedFilters);
    }

    // Rooms and free tables change while the page is open, so they reload together with the sessions.
    private async reload(page: number) {
        await this.run(
            forkJoin([
                this.api.listRooms(),
                this.api.listActiveTables(),
                this.api.searchSessions(this.appliedFilters, page),
            ]),
            ([rooms, tables, sessions]) => {
                this.rooms.set(rooms);
                this.tables.set(tables.content);
                this.sessions.set(sessions);
            },
            'Die Sitzungen konnten nicht geladen werden.',
        );
    }

    private startAutoRefresh() {
        timer(REFRESH_INTERVAL_MS, REFRESH_INTERVAL_MS)
            .pipe(
                filter(() => !this.busy() && !!this.sessions()),
                exhaustMap(() => this.refreshInBackground()),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe();
    }

    // Unlike reload(), this neither blocks the buttons nor clears messages.
    private async refreshInBackground() {
        const startedAt = this.actionCount;
        // An answer requested before a user action would bring the old state back.
        const outdated = () => this.destroyRef.destroyed || startedAt !== this.actionCount;
        try {
            const result = await this.fetch(
                this.api.searchSessions(this.appliedFilters, this.sessions()?.page.number ?? 0),
            );
            if (outdated()) return;
            this.refreshError.set('');
            this.sessions.set(result);
            await this.refreshQr(result.content, outdated);
        } catch (error: unknown) {
            if (!outdated())
                this.refreshError.set(
                    diningErrorMessage(
                        error,
                        'Die automatische Aktualisierung ist fehlgeschlagen.',
                    ),
                );
        }
    }

    // A manager may renew or revoke the shown code; guests must not scan one that no longer works.
    private async refreshQr(sessions: DiningSession[], outdated: () => boolean) {
        const shown = this.shownQr();
        if (!shown) return;
        const session = sessions.find(
            (item) => item.id === shown.sessionId && item.status === 'OPEN',
        );
        if (!session) {
            this.shownQr.set(null);
            return;
        }
        let token: AccessToken | null = null;
        let problem = '';
        try {
            token = await this.fetch(this.api.currentToken(session.id));
        } catch (error: unknown) {
            // 404: code revoked, 409: visit ended. Anything else says nothing about the code.
            if (!(error instanceof HttpErrorResponse) || ![404, 409].includes(error.status))
                throw error;
            problem = diningErrorMessage(error, 'Der QR-Code gilt nicht mehr.');
        }
        if (outdated() || this.shownQr()?.sessionId !== session.id) return;
        this.qrError.set(problem);
        if (token?.id === shown.token?.id) return;
        this.shownQr.set({ sessionId: session.id, token });
        this.message.set(
            token
                ? `Der QR-Code von ${session.tableLabel} wurde erneuert. Zeige den Gästen den neuen Code.`
                : '',
        );
    }

    private fetch<T>(request: Observable<T>) {
        return firstValueFrom(request.pipe(takeUntilDestroyed(this.destroyRef)));
    }

    private async loadQr(session: DiningSession) {
        const loaded = await this.run(
            this.api.currentToken(session.id),
            (token) => this.shownQr.set({ sessionId: session.id, token }),
            'Der QR-Code konnte nicht geladen werden.',
            this.qrError,
        );
        // Without a valid code the box still opens, so the error and "Neuer QR-Code" are right there.
        if (!loaded && !this.destroyRef.destroyed)
            this.shownQr.set({ sessionId: session.id, token: null });
    }

    private openEditor(session: DiningSession | null, trigger: HTMLElement) {
        this.editorTrigger = trigger;
        this.message.set('');
        this.error.set('');
        this.editor.set({ session });
        afterNextRender(() => this.sessionEditor()?.focusHeading(), { injector: this.injector });
    }

    private restoreFocus(trigger: HTMLElement | null) {
        afterNextRender(
            () => {
                if (trigger?.isConnected && !trigger.matches(':disabled')) trigger.focus();
                else this.openButton().nativeElement.focus();
            },
            { injector: this.injector },
        );
    }

    private async run<T>(
        request: Observable<T>,
        apply: (result: T) => void,
        fallback: string,
        target = this.error,
    ) {
        if (this.busy()) return false;
        this.actionCount++;
        this.busy.set(true);
        target.set('');
        this.message.set('');
        try {
            const result = await this.fetch(request);
            if (this.destroyRef.destroyed) return false;
            apply(result);
            return true;
        } catch (error: unknown) {
            if (!this.destroyRef.destroyed) target.set(diningErrorMessage(error, fallback));
            return false;
        } finally {
            if (!this.destroyRef.destroyed) this.busy.set(false);
        }
    }
}
