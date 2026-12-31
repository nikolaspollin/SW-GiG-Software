import {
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
import { form, FormField, maxLength, pattern, readonly, required } from '@angular/forms/signals';
import { finalize } from 'rxjs';
import { readGuestAccess } from '../shared/guest-access';
import { GuestQuestion, orderErrorMessage, OrderApi } from './order-api';

/** A question by staff and the guest's reply, which can be edited until staff confirm it. */
@Component({
    selector: 'app-question-reply',
    imports: [FormField],
    template: `
        @let current = question();
        <h3 tabindex="-1" #heading>{{ current.productName }}</h3>
        <p>Your note: {{ current.note }}</p>
        <p class="question">{{ current.question }}</p>
        <p aria-live="polite">{{ message() }}</p>
        @if (error()) {
            <p class="error" role="alert">{{ error() }}</p>
        }
        @if (canWrite()) {
            <form (submit)="send($event)" novalidate>
                <label>
                    Your reply
                    <textarea
                        rows="3"
                        [formField]="fields.reply"
                        [attr.aria-invalid]="showError()"
                        [attr.aria-describedby]="showError() ? 'reply-error-' + current.id : null"
                    ></textarea>
                </label>
                @if (showError()) {
                    <p class="error" [id]="'reply-error-' + current.id" role="alert">
                        Enter a reply with up to 500 characters.
                    </p>
                }
                <div class="actions">
                    <button type="submit" class="primary" [disabled]="busy() || fields().invalid()">
                        Send reply
                    </button>
                    @if (editing() || values().reply) {
                        <button type="button" (click)="discard()" [disabled]="busy()">
                            {{ editing() ? 'Discard changes' : 'Discard reply' }}
                        </button>
                    }
                </div>
            </form>
        } @else {
            <p class="question">Your reply: {{ current.reply }}</p>
            @if (current.status === 'ANSWERED') {
                <p>Our staff will check your reply. Your order has not changed yet.</p>
                <button type="button" (click)="editing.set(true)">Edit reply</button>
            } @else {
                <p>Confirmed by our staff. Any change to your order is listed under corrections.</p>
            }
        }
    `,
    styles: `
        :host {
            display: block;
            padding: 1rem;
            margin-bottom: 1rem;
            border: 2px solid #9c4b00;
            border-radius: 0.6rem;
            background: white;
        }
        h3,
        p {
            margin: 0 0 0.5rem;
            overflow-wrap: anywhere;
        }
        .question {
            font-weight: 700;
            white-space: pre-line;
        }
        label {
            display: grid;
            gap: 0.25rem;
        }
        .actions {
            display: flex;
            flex-wrap: wrap;
            gap: 0.5rem;
            margin-top: 0.75rem;
        }
    `,
})
export class QuestionReply {
    private readonly api = inject(OrderApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    readonly question = input.required<GuestQuestion>();
    readonly answered = output<GuestQuestion>();

    readonly editing = signal(false);
    readonly busy = signal(false);
    readonly message = signal('');
    readonly error = signal('');
    readonly canWrite = computed(() => {
        const { status } = this.question();
        return status === 'SENT' || (status === 'ANSWERED' && this.editing());
    });
    // Only a different stored reply replaces the text, so refreshing the order keeps an unsent one.
    private readonly storedReply = computed(() => this.question().reply ?? '');
    readonly values = linkedSignal(() => ({ reply: this.storedReply() }));
    readonly fields = form(this.values, (path) => {
        required(path.reply);
        pattern(path.reply, /\S/);
        maxLength(path.reply, 500);
        readonly(path.reply, () => this.busy());
    });
    readonly showError = computed(
        () => this.fields.reply().touched() && this.fields.reply().invalid(),
    );

    discard() {
        this.fields.reply().reset(this.storedReply());
        this.finish('');
    }

    send(event: Event) {
        event.preventDefault();
        if (this.busy() || this.fields().invalid()) return;
        this.busy.set(true);
        this.message.set('');
        this.error.set('');
        this.api
            .reply(readGuestAccess(), this.question(), this.values().reply)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.busy.set(false)),
            )
            .subscribe({
                next: (question) => {
                    this.answered.emit(question);
                    this.finish('Reply sent.');
                },
                error: (error: unknown) => this.error.set(orderErrorMessage(error)),
            });
    }

    private finish(message: string) {
        this.editing.set(false);
        this.error.set('');
        this.message.set(message);
        this.heading().nativeElement.focus();
    }
}
