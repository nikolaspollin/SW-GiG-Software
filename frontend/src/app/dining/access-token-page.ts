import { DatePipe } from '@angular/common';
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
    TOKEN_STATE_LABELS,
    type AccessToken,
    type Page,
    type RoomOption,
    type TokenFilters,
} from './dining-api';

// Managers mostly need the codes that currently work.
const DEFAULT_FILTERS: TokenFilters = { roomId: '', active: 'true' };

type TokenAction = { token: AccessToken; kind: 'rotate' | 'revoke' };

/** Manager overview of the QR codes of all visits, to search, show, renew and revoke them. */
@Component({
    selector: 'app-access-token-page',
    imports: [DatePipe, FormField, DeleteDialog],
    templateUrl: './access-token-page.html',
    styleUrls: ['../shared/styles/management-page.css', './dining-page.css'],
})
export class AccessTokenPage implements OnInit {
    private readonly api = inject(DiningApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly refreshButton =
        viewChild.required<ElementRef<HTMLButtonElement>>('refreshButton');
    private appliedFilters = DEFAULT_FILTERS;
    private actionCount = 0;

    readonly stateLabels = TOKEN_STATE_LABELS;
    readonly qrImageUrl = qrImageUrl;
    readonly rooms = signal<RoomOption[]>([]);
    readonly tokens = signal<Page<AccessToken> | null>(null);
    // Only one QR image at a time; it contains the secret link and should not stay on screen.
    readonly shownQrId = signal<string | null>(null);
    readonly pendingAction = signal<TokenAction | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly refreshError = signal('');
    readonly actionError = signal('');
    readonly message = signal('');

    readonly filters = signal<TokenFilters>(DEFAULT_FILTERS);
    readonly filterForm = form(this.filters);

    readonly actionTitle = computed(() =>
        this.pendingAction()?.kind === 'rotate' ? 'QR-Code erneuern?' : 'QR-Code widerrufen?',
    );
    readonly actionDescription = computed(() => {
        const pending = this.pendingAction();
        if (!pending) return '';
        const table = `${pending.token.tableLabel} (${pending.token.roomName})`;
        return pending.kind === 'rotate'
            ? `Der alte Code von ${table} funktioniert sofort nicht mehr. Der Service zeigt den Gästen danach den neuen Code.`
            : `Der Code von ${table} funktioniert sofort nicht mehr. Der Service kann auf der Sitzungsseite einen neuen Code erzeugen.`;
    });
    readonly actionLabel = computed(() =>
        this.pendingAction()?.kind === 'rotate' ? 'Erneuern' : 'Widerrufen',
    );

    ngOnInit() {
        void this.reload(0);
        this.startAutoRefresh();
    }

    refresh() {
        void this.reload(this.tokens()?.page.number ?? 0);
    }

    search(event: Event) {
        event.preventDefault();
        void this.loadTokens(0, this.filters());
    }

    async loadTokens(page = 0, filters = this.appliedFilters) {
        await this.run(
            this.api.searchTokens(filters, page),
            (result) => {
                this.appliedFilters = filters;
                this.tokens.set(result);
            },
            'Die QR-Codes konnten nicht geladen werden.',
        );
    }

    toggleQr(token: AccessToken) {
        this.shownQrId.update((id) => (id === token.id ? null : token.id));
    }

    requestAction(action: TokenAction) {
        if (this.busy()) return;
        this.actionError.set('');
        this.pendingAction.set(action);
    }

    cancelAction() {
        if (this.busy()) return;
        this.pendingAction.set(null);
        this.actionError.set('');
    }

    async confirmAction() {
        const pending = this.pendingAction();
        if (!pending) return;
        let rotated: AccessToken | null = null;
        const request: Observable<AccessToken | void> =
            pending.kind === 'rotate'
                ? this.api.rotateToken(pending.token.id)
                : this.api.revokeToken(pending.token.id);
        const done = await this.run(
            request,
            (result) => {
                if (result) rotated = result;
                this.pendingAction.set(null);
            },
            'Die Änderung ist fehlgeschlagen.',
            this.actionError,
        );
        if (done) {
            const verb = pending.kind === 'rotate' ? 'erneuert' : 'widerrufen';
            await this.afterChange(
                rotated,
                `Der QR-Code von ${pending.token.tableLabel} wurde ${verb}.`,
            );
        }
    }

    // A rotated code is shown at once, because the guests need it next.
    private async afterChange(shown: AccessToken | null, success: string) {
        this.shownQrId.set(shown?.id ?? null);
        await this.reload(this.tokens()?.page.number ?? 0);
        if (!this.destroyRef.destroyed) {
            this.message.set(success);
            this.restoreFocus();
        }
    }

    private async reload(page: number) {
        await this.run(
            forkJoin([this.api.listRooms(), this.api.searchTokens(this.appliedFilters, page)]),
            ([rooms, tokens]) => {
                this.rooms.set(rooms);
                this.tokens.set(tokens);
            },
            'Die QR-Codes konnten nicht geladen werden.',
        );
    }

    private startAutoRefresh() {
        timer(REFRESH_INTERVAL_MS, REFRESH_INTERVAL_MS)
            .pipe(
                filter(() => !this.busy() && !!this.tokens()),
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
                this.api.searchTokens(this.appliedFilters, this.tokens()?.page.number ?? 0),
            );
            if (outdated()) return;
            this.refreshError.set('');
            this.tokens.set(result);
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

    private fetch<T>(request: Observable<T>) {
        return firstValueFrom(request.pipe(takeUntilDestroyed(this.destroyRef)));
    }

    // The button that opened the dialog may be gone after the reload, so focus goes to a fixed place.
    private restoreFocus() {
        afterNextRender(() => this.refreshButton().nativeElement.focus(), {
            injector: this.injector,
        });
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
