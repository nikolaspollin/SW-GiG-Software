import { DatePipe } from '@angular/common';
import { Component, computed, DestroyRef, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { Observable } from 'rxjs';
import { Pagination } from '../shared/management/pagination';
import { Batch, BatchApi, BatchItem, BatchPage } from './batch-api';
import { preparationErrorMessage, Station } from './preparation-api';
import type { Ticket } from './ticket-api';

const filters = { product: '', status: '' };

@Component({
    selector: 'app-preparation-batches',
    imports: [Pagination, DatePipe, FormField],
    templateUrl: './preparation-batches.html',
    styleUrls: ['../shared/styles/management-page.css', './preparation-batches.css'],
})
export class PreparationBatches {
    readonly station = input.required<Station>();
    readonly tickets = input.required<Ticket[]>();
    readonly manager = input.required<boolean>();
    readonly disabled = input.required<boolean>();
    private readonly api = inject(BatchApi);
    private readonly destroyRef = inject(DestroyRef);
    readonly open = signal(false);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly message = signal('');
    readonly results = signal<BatchPage | null>(null);
    readonly query = signal(filters);
    readonly searchForm = form(this.query, (path) => maxLength(path.product, 255));
    readonly editing = signal<string | null>(null);
    readonly choices = signal<BatchItem[]>([]);
    readonly selected = signal<string[]>([]);
    readonly labels = { DRAFT: 'Entwurf', APPROVED: 'Freigegeben', DISCARDED: 'Verworfen' };
    readonly queue = computed(() => new Map(this.tickets().map((t) => [t.id, t])));

    toggle() {
        this.open.update((value) => !value);
        if (this.open()) this.search();
    }

    search(page = 0, message = '') {
        this.editing.set(null);
        const { product, status } = this.query();
        this.request(this.api.search(this.station().id, product.trim(), status, page), (result) => {
            this.results.set(result);
            this.message.set(message);
        });
    }

    private matches(batch: Batch, item: BatchItem) {
        return this.queue()
            .get(item.ticketId)
            ?.items.some(
                (i) =>
                    i.orderItemId === item.itemId &&
                    i.productId === batch.productId &&
                    i.quantity === item.quantity &&
                    !i.note?.trim() &&
                    !i.extras?.trim(),
            );
    }

    itemStatus(batch: Batch, item: BatchItem) {
        const ticket = this.queue().get(item.ticketId);
        if (!ticket || !this.matches(batch, item)) return 'Geändert oder nicht mehr offen';
        if (ticket.shortage) return 'Zutat fehlt';
        if (ticket.status === 'READY') return 'Servierbereit';
        if (ticket.status === 'IN_PROGRESS') return 'In Arbeit';
        return ticket.urgent ? 'Eilig' : 'Wartet';
    }

    canApprove(batch: Batch) {
        return (
            batch.items.length <= this.station().capacity &&
            batch.items.every((i) => {
                const ticket = this.queue().get(i.ticketId);
                return ticket?.status === 'QUEUED' && !ticket.shortage && this.matches(batch, i);
            })
        );
    }

    suggest() {
        this.request(this.api.suggest(this.station().id), () => {
            this.searchForm().reset(filters);
            this.search(0, 'Vorschlag erstellt. Bitte prüfen.');
        });
    }

    edit(batch: Batch) {
        this.request(this.api.choices(this.station().id, batch), (items) => {
            this.choices.set(items);
            this.selected.set(
                items
                    .filter((i) => batch.items.some((b) => b.itemId === i.itemId))
                    .map((i) => i.itemId),
            );
            this.editing.set(batch.id);
        });
    }

    select(id: string, checked: boolean) {
        this.selected.update((ids) =>
            checked ? [...ids, id] : ids.filter((value) => value !== id),
        );
    }

    save(batch: Batch) {
        this.change(
            this.api.edit(this.station().id, batch, this.selected()),
            'Gruppe gespeichert.',
        );
    }

    approve(batch: Batch) {
        this.change(this.api.approve(this.station().id, batch), 'Gruppe freigegeben.');
    }

    discard(batch: Batch) {
        this.change(this.api.discard(this.station().id, batch), 'Vorschlag verworfen.');
    }

    remove(batch: Batch, item: BatchItem) {
        this.change(this.api.remove(this.station().id, batch, item), 'Position aus Plan genommen.');
    }

    private change(change: Observable<void>, message: string) {
        this.request(change, () => this.search(0, message));
    }

    private request<T>(request: Observable<T>, done: (value: T) => void) {
        if (this.busy()) return;
        this.busy.set(true);
        this.error.set('');
        this.message.set('');
        request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
            next: (value) => {
                this.busy.set(false);
                done(value);
            },
            error: (error) => {
                this.busy.set(false);
                this.error.set(
                    preparationErrorMessage(
                        error,
                        'Gruppen konnten nicht geladen oder geändert werden.',
                    ),
                );
            },
        });
    }
}
