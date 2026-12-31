import {
    Component,
    computed,
    DestroyRef,
    ElementRef,
    inject,
    input,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize, Observable } from 'rxjs';
import type { Order } from '../order/order-api';
import { amendmentErrorMessage } from './amendment-api';
import { Clarification, ClarificationApi, ClarificationInput } from './clarification-api';
import { ClarificationEditor } from './clarification-editor';
import { ClarificationSummary } from './clarification-summary';
import type { ServiceOrder } from './service-order-api';

interface OpenEditor {
    order: Order;
    // null for a new clarification
    clarification: Clarification | null;
}

/** Questions to the guest about unclear notes of one order, and the replies. */
@Component({
    selector: 'app-order-clarifications',
    imports: [ClarificationEditor, ClarificationSummary],
    template: `
        @if (hasNotes() || entry().clarifications.length) {
            <h4 tabindex="-1" #heading>Rückfragen</h4>
            <p aria-live="polite">{{ message() }}</p>
            @if (error()) {
                <p class="error" role="alert">{{ error() }}</p>
            }
            @for (clarification of entry().clarifications; track clarification.id) {
                <div class="clarification">
                    <app-clarification-summary [clarification]="clarification" />
                    @if (clarification.status === 'DRAFT') {
                        <div class="actions">
                            <button
                                type="button"
                                class="primary"
                                (click)="send(clarification)"
                                [disabled]="locked()"
                            >
                                Freigeben und senden
                            </button>
                            <button
                                type="button"
                                (click)="openEditor(clarification)"
                                [disabled]="locked()"
                            >
                                Rückfrage bearbeiten
                            </button>
                            <button
                                type="button"
                                class="danger"
                                (click)="delete(clarification)"
                                [disabled]="locked()"
                            >
                                Rückfrage löschen
                            </button>
                        </div>
                    } @else if (clarification.status === 'ANSWERED') {
                        <div class="actions">
                            <button
                                type="button"
                                class="primary"
                                (click)="confirm(clarification)"
                                [disabled]="locked()"
                            >
                                Antwort bestätigen
                            </button>
                        </div>
                    }
                </div>
            }
            @if (editor(); as open) {
                <app-clarification-editor
                    [order]="open.order"
                    [clarification]="open.clarification"
                    [busy]="busy()"
                    (saved)="save(open, $event)"
                    (cancelled)="closeEditor()"
                />
            } @else if (hasNotes()) {
                <button type="button" (click)="openEditor()" [disabled]="locked()">
                    Rückfrage stellen
                </button>
            }
        }
    `,
    styleUrl: '../shared/styles/management-actions.css',
    styles: `
        :host {
            display: block;
            margin: 0.75rem 0;
        }
        h4,
        p {
            margin: 0;
        }
        .clarification {
            margin: 0.75rem 0;
            padding-left: 0.75rem;
            border-left: 3px solid #9c4b00;
        }
        .actions {
            margin-top: 0.5rem;
        }
    `,
})
export class OrderClarifications {
    private readonly api = inject(ClarificationApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly heading = viewChild<ElementRef<HTMLElement>>('heading');

    readonly entry = input.required<ServiceOrder>();
    // The order has to be loaded again.
    readonly changed = output<void>();

    readonly message = signal('');
    readonly error = signal('');
    readonly busy = signal(false);
    // Keeps the order as it was opened, so loading the orders again does not reset the form.
    readonly editor = signal<OpenEditor | null>(null);
    readonly locked = computed(() => this.busy() || !!this.editor());
    readonly hasNotes = computed(() => this.entry().order.items.some((item) => item.note));

    openEditor(clarification: Clarification | null = null) {
        this.message.set('');
        this.error.set('');
        this.editor.set({ order: this.entry().order, clarification });
    }

    closeEditor() {
        this.editor.set(null);
        this.heading()?.nativeElement.focus();
    }

    save({ order, clarification }: OpenEditor, input: ClarificationInput) {
        this.run(
            clarification
                ? this.api.edit(clarification, input.question)
                : this.api.create(order.id, input),
            'Rückfrage als Entwurf gespeichert.',
        );
    }

    send(clarification: Clarification) {
        this.run(this.api.send(clarification), 'Rückfrage gesendet.');
    }

    confirm(clarification: Clarification) {
        this.run(
            this.api.confirm(clarification),
            'Antwort bestätigt. Korrigiere die Bestellung, falls sich etwas ändert.',
        );
    }

    delete(clarification: Clarification) {
        this.run(this.api.delete(clarification), 'Rückfrage gelöscht.');
    }

    private run(request: Observable<unknown>, success: string) {
        this.busy.set(true);
        this.message.set('');
        this.error.set('');
        request
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.busy.set(false)),
            )
            .subscribe({
                next: () => {
                    this.message.set(success);
                    this.closeEditor();
                    this.changed.emit();
                },
                error: (error: unknown) =>
                    this.error.set(
                        amendmentErrorMessage(
                            error,
                            'Die Rückfrage konnte nicht gespeichert werden.',
                        ),
                    ),
            });
    }
}
