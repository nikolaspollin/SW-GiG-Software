import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
    Component,
    DestroyRef,
    ElementRef,
    inject,
    OnInit,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, max, maxLength, min, required, validate } from '@angular/forms/signals';
import { ActivatedRoute, Router } from '@angular/router';
import { firstValueFrom, Observable } from 'rxjs';
import { Feedback, FeedbackApi, FeedbackInput } from './feedback-api';

const ACCESS_TOKEN_KEY = 'gig.guest-access';

interface FeedbackValues {
    rating: number;
    text: string;
}

@Component({
    selector: 'app-feedback-page',
    imports: [DatePipe, FormField],
    templateUrl: './feedback-page.html',
    styleUrl: './feedback-page.css',
})
export class FeedbackPage implements OnInit {
    private readonly api = inject(FeedbackApi);
    private readonly route = inject(ActivatedRoute);
    private readonly router = inject(Router);
    private readonly destroyRef = inject(DestroyRef);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    private token = '';
    private sessionRevision = 0;

    readonly hasAccess = signal(false);
    readonly entries = signal<Feedback[]>([]);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly message = signal('');
    readonly editingId = signal<string | null>(null);
    readonly attempted = signal(false);
    readonly blocked = signal(false);

    readonly values = signal<FeedbackValues>({ rating: 5, text: '' });

    readonly fields = form(this.values, (path) => {
        required(path.rating);
        min(path.rating, 1);
        max(path.rating, 5);
        validate(path.rating, ({ value }) =>
            Number.isInteger(value()) ? null : { kind: 'integer' },
        );
        maxLength(path.text, 1000);
    });

    ngOnInit() {
        this.route.fragment
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((fragment) => this.useAccessFrom(fragment));
        this.destroyRef.onDestroy(() => this.sessionRevision++);
    }

    async reload() {
        await this.run(
            (token) => this.api.list(token),
            (entries) => {
                this.entries.set(entries);
                this.blocked.set(false);
            },
        );
    }

    edit(entry: Feedback) {
        this.editingId.set(entry.id);
        this.values.set({ rating: entry.rating, text: entry.text ?? '' });
        this.attempted.set(false);
        this.error.set('');
        this.message.set('');
    }

    cancelEdit() {
        this.editingId.set(null);
        this.resetForm();
        this.attempted.set(false);
        this.error.set('');
        this.message.set('');
    }

    async submit(event: Event) {
        event.preventDefault();
        this.attempted.set(true);
        if (this.busy() || this.fields().invalid()) return;

        const input: FeedbackInput = {
            rating: this.values().rating,
            text: this.normalizedText(),
        };
        const editingId = this.editingId();

        if (editingId) {
            await this.run(
                (token) => this.api.update(token, editingId, input),
                (updated) => {
                    this.entries.update((entries) =>
                        entries.map((entry) => (entry.id === updated.id ? updated : entry)),
                    );
                    this.editingId.set(null);
                    this.resetForm();
                    this.attempted.set(false);
                    this.message.set('Feedback updated.');
                    this.heading().nativeElement.focus();
                },
                editingId,
            );
        } else {
            await this.run(
                (token) => this.api.create(token, input),
                (created) => {
                    this.entries.update((entries) => [created, ...entries]);
                    this.resetForm();
                    this.attempted.set(false);
                    this.message.set('Thanks for your feedback!');
                    this.heading().nativeElement.focus();
                },
            );
        }
    }

    async remove(entry: Feedback) {
        await this.run(
            (token) => this.api.remove(token, entry.id),
            () => {
                this.entries.update((entries) => entries.filter((item) => item.id !== entry.id));
                if (this.editingId() === entry.id) {
                    this.editingId.set(null);
                    this.resetForm();
                }
                this.message.set('Feedback deleted.');
                this.heading().nativeElement.focus();
            },
            entry.id,
        );
    }

    private normalizedText(): string | null {
        const text = this.values().text.trim();
        return text === '' ? null : text;
    }

    private resetForm() {
        this.values.set({ rating: 5, text: '' });
    }

    private useAccessFrom(fragment: string | null) {
        const incoming = new URLSearchParams(fragment ?? '').get('access');
        if (incoming) {
            sessionStorage.setItem(ACCESS_TOKEN_KEY, incoming);
            void this.router.navigate([], {
                relativeTo: this.route,
                fragment: undefined,
                replaceUrl: true,
            });
        }

        const token = sessionStorage.getItem(ACCESS_TOKEN_KEY) ?? '';
        if (token === this.token) return;

        this.token = token;
        this.sessionRevision++;
        this.busy.set(false);
        this.entries.set([]);
        this.editingId.set(null);
        this.attempted.set(false);
        this.blocked.set(false);
        this.error.set('');
        this.message.set('');
        this.resetForm();
        this.hasAccess.set(!!token);
        if (token) void this.reload();
    }

    private async run<T>(
        request: (token: string) => Observable<T>,
        apply: (result: T) => void,
        missingId?: string,
    ) {
        if (this.busy()) return;

        const token = this.token;
        const revision = this.sessionRevision;
        const isCurrent = () => revision === this.sessionRevision;

        this.busy.set(true);
        this.error.set('');
        this.message.set('');
        let missing = false;
        try {
            const result = await firstValueFrom(request(token));
            if (isCurrent()) apply(result);
        } catch (error: unknown) {
            if (isCurrent()) {
                if (missingId && error instanceof HttpErrorResponse && error.status === 404) {
                    missing = true;
                    if (this.editingId() === missingId) {
                        this.editingId.set(null);
                        this.resetForm();
                        this.attempted.set(false);
                    }
                } else {
                    this.showError(error);
                }
            }
        } finally {
            if (isCurrent()) this.busy.set(false);
        }

        if (missing && isCurrent()) {
            await this.reload();
            if (isCurrent()) {
                this.message.set('This feedback was deleted.');
                this.heading().nativeElement.focus();
            }
        }
    }

    private showError(error: unknown) {
        const detail: unknown = error instanceof HttpErrorResponse ? error.error?.detail : null;
        this.error.set(
            typeof detail === 'string'
                ? detail
                : 'Could not reach the restaurant. Please try again.',
        );
        if (error instanceof HttpErrorResponse && [401, 403, 409].includes(error.status)) {
            this.entries.set([]);
            this.editingId.set(null);
            this.blocked.set(true);
            this.resetForm();
        }
    }
}
