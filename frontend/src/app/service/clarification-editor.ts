import {
    afterNextRender,
    Component,
    computed,
    DestroyRef,
    ElementRef,
    inject,
    input,
    linkedSignal,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
    disabled,
    form,
    FormField,
    maxLength,
    pattern,
    readonly,
    required,
} from '@angular/forms/signals';
import { finalize } from 'rxjs';
import type { Order } from '../order/order-api';
import { Clarification, ClarificationApi, ClarificationInput } from './clarification-api';

/** Writes a question about the note of an ordered item, on request with a suggestion by the AI. */
@Component({
    selector: 'app-clarification-editor',
    imports: [FormField],
    template: `
        <form (submit)="submit($event)" novalidate>
            <h5 tabindex="-1" #heading>
                {{ clarification() ? 'Rückfrage bearbeiten' : 'Rückfrage stellen' }}
            </h5>
            @if (clarification(); as edited) {
                <p>{{ edited.productName }}, Notiz: {{ edited.note }}</p>
            } @else {
                <label>
                    Position
                    <select [formField]="fields.itemId" (change)="resetQuestion()">
                        @for (item of itemsWithNote(); track item.id) {
                            <option [value]="item.id">{{ item.name }}: {{ item.note }}</option>
                        }
                    </select>
                </label>
            }
            <label>
                Frage an den Gast
                <textarea
                    rows="3"
                    [formField]="fields.question"
                    [attr.aria-invalid]="showError()"
                    [attr.aria-describedby]="showError() ? errorId() : null"
                ></textarea>
            </label>
            @if (showError()) {
                <p class="error" [id]="errorId()" role="alert">
                    Bitte gib eine Frage mit höchstens 500 Zeichen ein.
                </p>
            }
            <p aria-live="polite">{{ suggestionMessage() }}</p>
            <div class="actions">
                <button type="button" (click)="suggest()" [disabled]="locked()">
                    Frage von KI vorschlagen
                </button>
                <button type="submit" class="primary" [disabled]="!canSave()">
                    Entwurf speichern
                </button>
                <button type="button" (click)="cancelled.emit()" [disabled]="busy()">
                    Abbrechen
                </button>
            </div>
        </form>
    `,
    styleUrl: '../shared/styles/management-actions.css',
    styles: `
        form {
            display: grid;
            gap: 0.75rem;
            margin: 1rem 0;
            padding: 1rem;
            border: 2px solid #476357;
            border-radius: 0.6rem;
            background: white;
        }
        h5,
        p {
            margin: 0;
            overflow-wrap: anywhere;
        }
        h5 {
            font-size: 1rem;
        }
        label {
            display: grid;
            gap: 0.25rem;
            min-width: 0;
        }
        select,
        textarea {
            width: 100%;
        }
    `,
})
export class ClarificationEditor {
    private readonly api = inject(ClarificationApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    readonly order = input.required<Order>();
    readonly clarification = input<Clarification | null>(null);
    readonly busy = input(false);
    readonly saved = output<ClarificationInput>();
    readonly cancelled = output<void>();

    readonly suggesting = signal(false);
    readonly suggestionMessage = signal('');
    readonly locked = computed(() => this.busy() || this.suggesting());
    readonly itemsWithNote = computed(() => this.order().items.filter((item) => item.note));
    readonly values = linkedSignal<ClarificationInput>(() => ({
        itemId: this.clarification()?.itemId ?? this.itemsWithNote()[0].id,
        question: this.clarification()?.question ?? '',
    }));
    readonly fields = form(this.values, (path) => {
        required(path.question);
        pattern(path.question, /\S/);
        maxLength(path.question, 500);
        disabled(path.itemId, () => this.locked());
        readonly(path.question, () => this.locked());
    });
    readonly canSave = computed(() => !this.locked() && this.fields().valid());
    readonly showError = computed(
        () => this.fields.question().touched() && this.fields.question().invalid(),
    );
    readonly errorId = computed(() => `question-error-${this.order().id}`);

    constructor() {
        afterNextRender(() => this.heading().nativeElement.focus());
    }

    resetQuestion() {
        this.fields.question().reset('');
        this.suggestionMessage.set('');
    }

    suggest() {
        const { itemId } = this.values();
        const draft = this.clarification();
        this.suggesting.set(true);
        this.suggestionMessage.set('Vorschlag wird geladen …');
        const request = draft
            ? this.api.suggestForDraft(draft.id)
            : this.api.suggest(this.order().id, itemId);
        request
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.suggesting.set(false)),
            )
            .subscribe({
                next: ({ question }) => {
                    if (this.values().itemId !== itemId) return;
                    this.values.set({ itemId, question });
                    this.suggestionMessage.set('Vorschlag der KI. Bitte vor dem Speichern prüfen.');
                },
                error: () =>
                    this.suggestionMessage.set(
                        'Gerade ist kein KI-Vorschlag möglich. Bitte formuliere die Frage selbst.',
                    ),
            });
    }

    submit(event: Event) {
        event.preventDefault();
        if (this.canSave()) this.saved.emit(this.values());
    }
}
