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
import { form, FormField, max, min } from '@angular/forms/signals';
import { firstValueFrom, forkJoin, of, switchMap, type Observable } from 'rxjs';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import {
    FloorApi,
    floorErrorMessage,
    type DiningTable,
    type Room,
    type RoomFields,
    type TableFilters,
    type TablePage,
} from './floor-api';
import { RoomEditor } from './room-editor';
import { TableEditor, type TableSave } from './table-editor';

const EMPTY_FILTERS: TableFilters = { roomId: '', minCapacity: null, active: '' };

type EditorState = { kind: 'room'; room: Room | null } | { kind: 'table'; table: DiningTable | null };
type RetireRequest = { kind: 'room'; room: Room } | { kind: 'table'; table: DiningTable };

/** Manager page to maintain the rooms of the restaurant and search, create and retire their tables. */
@Component({
    selector: 'app-floor-page',
    imports: [FormField, RoomEditor, TableEditor, DeleteDialog],
    templateUrl: './floor-page.html',
    styleUrls: ['../shared/styles/management-page.css', './floor-page.css'],
})
export class FloorPage implements OnInit {
    private readonly api = inject(FloorApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly roomEditor = viewChild(RoomEditor);
    private readonly tableEditor = viewChild(TableEditor);
    private readonly newRoomButton = viewChild.required<ElementRef<HTMLButtonElement>>('newRoomButton');
    // Paging keeps the last submitted filters, not what is typed but not yet searched.
    private appliedFilters = EMPTY_FILTERS;
    private editorTrigger: HTMLElement | null = null;

    readonly rooms = signal<Room[]>([]);
    readonly activeRooms = computed(() => this.rooms().filter((room) => room.active));
    // A new table starts in the filtered room, but only if tables can still be added there.
    readonly preselectedRoomId = computed(() => {
        const roomId = this.filters().roomId;
        return this.activeRooms().some((room) => room.id === roomId) ? roomId : '';
    });
    readonly tables = signal<TablePage | null>(null);
    readonly editor = signal<EditorState | null>(null);
    readonly pendingRetire = signal<RetireRequest | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly retireError = signal('');
    readonly message = signal('');

    readonly filters = signal<TableFilters>(EMPTY_FILTERS);
    readonly filterForm = form(this.filters, (path) => {
        min(path.minCapacity, 1);
        max(path.minCapacity, 20);
    });

    readonly retireTitle = computed(() =>
        this.pendingRetire()?.kind === 'room' ? 'Raum stilllegen?' : 'Tisch stilllegen?',
    );
    readonly retireDescription = computed(() => {
        const pending = this.pendingRetire();
        if (!pending) return '';
        return pending.kind === 'room'
            ? `„${pending.room.name}“ wird stillgelegt. Die Daten bleiben erhalten.`
            : `„${pending.table.label}“ (${pending.table.roomName}) wird stillgelegt. Gäste können dort nicht mehr platziert werden.`;
    });

    ngOnInit() {
        void this.reload(0);
    }

    refresh() {
        void this.reload(this.tables()?.page.number ?? 0);
    }

    search(event: Event) {
        event.preventDefault();
        if (this.filterForm().valid()) void this.loadTables(0, this.filters());
    }

    async loadTables(page = 0, filters = this.appliedFilters) {
        await this.run(
            this.fetchTables(filters, page),
            (result) => {
                this.appliedFilters = filters;
                this.tables.set(result);
            },
            'Die Tische konnten nicht geladen werden.',
        );
    }

    async showTablesOf(room: Room) {
        const filters = { ...EMPTY_FILTERS, roomId: room.id };
        this.filters.set(filters);
        await this.loadTables(0, filters);
    }

    newRoom(event: Event) {
        this.openEditor({ kind: 'room', room: null }, event);
    }

    async editRoom(room: Room, event: Event) {
        const trigger = event.currentTarget as HTMLElement;
        // Reload the room so the form starts from the current values and version.
        await this.run(
            this.api.getRoom(room.id),
            (current) => this.openEditor({ kind: 'room', room: current }, trigger),
            'Der Raum konnte nicht geladen werden.',
        );
    }

    newTable(event: Event) {
        this.openEditor({ kind: 'table', table: null }, event);
    }

    async editTable(table: DiningTable, event: Event) {
        const trigger = event.currentTarget as HTMLElement;
        // Reload the table so the form never starts from a stale list entry.
        await this.run(
            this.api.getTable(table.roomId, table.id),
            (current) => this.openEditor({ kind: 'table', table: current }, trigger),
            'Der Tisch konnte nicht geladen werden.',
        );
    }

    closeEditor() {
        this.editor.set(null);
        this.error.set('');
        this.restoreFocus(this.editorTrigger);
    }

    async saveRoom(fields: RoomFields) {
        const current = this.editor();
        const room = current?.kind === 'room' ? current.room : null;
        const request = room
            ? this.api.updateRoom(room.id, room.version, fields)
            : this.api.createRoom(fields);
        await this.saveWith(request, 'Raum gespeichert.', 'Der Raum konnte nicht gespeichert werden.');
    }

    async saveTable({ roomId, fields }: TableSave) {
        const current = this.editor();
        const table = current?.kind === 'table' ? current.table : null;
        const request = table
            ? this.api.updateTable(table.roomId, table.id, table.version, fields)
            : this.api.createTable(roomId, fields);
        await this.saveWith(request, 'Tisch gespeichert.', 'Der Tisch konnte nicht gespeichert werden.');
    }

    requestRetire(request: RetireRequest) {
        if (this.busy()) return;
        this.retireError.set('');
        this.pendingRetire.set(request);
    }

    cancelRetire() {
        if (this.busy()) return;
        this.pendingRetire.set(null);
        this.retireError.set('');
    }

    async confirmRetire() {
        const pending = this.pendingRetire();
        if (!pending) return;
        const request =
            pending.kind === 'room'
                ? this.api.retireRoom(pending.room.id)
                : this.api.retireTable(pending.table.roomId, pending.table.id);
        const done = await this.run(
            request,
            () => this.pendingRetire.set(null),
            'Das Stilllegen ist fehlgeschlagen.',
            this.retireError,
        );
        if (done) {
            this.editor.set(null);
            await this.reload(this.tables()?.page.number ?? 0);
            if (!this.destroyRef.destroyed) {
                const name = pending.kind === 'room' ? pending.room.name : pending.table.label;
                this.message.set(`„${name}“ wurde stillgelegt.`);
                this.restoreFocus(null);
            }
        }
    }

    private async saveWith(request: Observable<unknown>, success: string, fallback: string) {
        const saved = await this.run(request, () => this.editor.set(null), fallback);
        if (saved) {
            // Rooms show the number of active tables and tables show their room, so both lists reload.
            await this.reload(this.tables()?.page.number ?? 0);
            if (!this.destroyRef.destroyed) {
                this.message.set(success);
                this.restoreFocus(this.editorTrigger);
            }
        }
    }

    private async reload(page: number) {
        await this.run(
            forkJoin([this.api.listRooms(), this.fetchTables(this.appliedFilters, page)]),
            ([rooms, tables]) => {
                this.rooms.set(rooms);
                this.tables.set(tables);
            },
            'Räume und Tische konnten nicht geladen werden.',
        );
    }

    private fetchTables(filters: TableFilters, page: number): Observable<TablePage> {
        return this.api.searchTables(filters, page).pipe(
            // Retiring or editing a table can remove the last entry of a page, so the requested page can be gone.
            switchMap((result) =>
                page > 0 && page >= result.page.totalPages
                    ? this.api.searchTables(filters, Math.max(0, result.page.totalPages - 1))
                    : of(result),
            ),
        );
    }

    private openEditor(state: EditorState, eventOrTrigger: Event | HTMLElement) {
        this.editorTrigger =
            eventOrTrigger instanceof HTMLElement
                ? eventOrTrigger
                : (eventOrTrigger.currentTarget as HTMLElement);
        this.message.set('');
        this.error.set('');
        this.editor.set(state);
        afterNextRender(
            () => (state.kind === 'room' ? this.roomEditor() : this.tableEditor())?.focusHeading(),
            { injector: this.injector },
        );
    }

    private restoreFocus(trigger: HTMLElement | null) {
        afterNextRender(
            () => {
                if (trigger?.isConnected && !trigger.matches(':disabled')) trigger.focus();
                else this.newRoomButton().nativeElement.focus();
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
        this.busy.set(true);
        target.set('');
        this.message.set('');
        try {
            const result = await firstValueFrom(request.pipe(takeUntilDestroyed(this.destroyRef)));
            if (this.destroyRef.destroyed) return false;
            apply(result);
            return true;
        } catch (error: unknown) {
            if (!this.destroyRef.destroyed) target.set(floorErrorMessage(error, fallback));
            return false;
        } finally {
            if (!this.destroyRef.destroyed) this.busy.set(false);
        }
    }
}
