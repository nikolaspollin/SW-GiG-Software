import {
    afterNextRender,
    Component,
    DestroyRef,
    ElementRef,
    inject,
    Injector,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, validate } from '@angular/forms/signals';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { staffErrorMessage } from '../staff/staff-api';
import { InvitationApi, type Invitation } from './invitation-api';
import { newPassword } from './password-rules';

/** Lets an invited person choose their password with the link from the invitation email. */
@Component({
    selector: 'app-invitation-page',
    imports: [FormField, RouterLink],
    templateUrl: './invitation-page.html',
    styleUrls: ['../auth/login-page.css', './account-page.css'],
})
export class InvitationPage {
    private readonly api = inject(InvitationApi);
    private readonly injector = inject(Injector);
    private readonly result = viewChild<ElementRef<HTMLElement>>('result');
    private token = '';

    readonly invitation = signal<Invitation | null>(null);
    readonly accepted = signal(false);
    readonly busy = signal(false);
    readonly attempted = signal(false);
    readonly error = signal('');

    readonly values = signal({ password: '', repeated: '' });
    readonly fields = form(this.values, (path) => {
        validate(path.password, newPassword);
        validate(path.repeated, ({ value, valueOf }) =>
            value() === valueOf(path.password) ? null : { kind: 'different' },
        );
    });

    constructor() {
        // The token sits behind "#", which browsers never send to a server.
        // Opening another invitation in the same tab only changes this part, so the page keeps listening.
        inject(ActivatedRoute)
            .fragment.pipe(takeUntilDestroyed(inject(DestroyRef)))
            .subscribe((fragment) => {
                this.token = new URLSearchParams(fragment ?? '').get('token') ?? '';
                void this.load();
            });
    }

    async submit(event: Event) {
        event.preventDefault();
        this.attempted.set(true);
        if (this.busy() || this.fields().invalid()) return;

        this.busy.set(true);
        this.error.set('');
        try {
            await firstValueFrom(this.api.accept(this.token, this.values().password));
            this.accepted.set(true);
            // The form is gone now, so keyboard and screen reader users continue at the result.
            afterNextRender(() => this.result()?.nativeElement.focus(), {
                injector: this.injector,
            });
        } catch (error: unknown) {
            this.error.set(
                staffErrorMessage(error, 'Das Passwort konnte nicht gespeichert werden.'),
            );
        } finally {
            this.busy.set(false);
        }
    }

    private async load() {
        const token = this.token;
        this.invitation.set(null);
        this.accepted.set(false);
        this.error.set('');
        // What was typed for the previous invitation must not end up as the password of the next person.
        this.values.set({ password: '', repeated: '' });
        this.fields().reset();
        this.attempted.set(false);
        if (!token) {
            this.error.set(
                'Der Einladungslink ist unvollständig. Öffne ihn direkt aus der E-Mail.',
            );
            return;
        }
        try {
            const invitation = await firstValueFrom(this.api.lookup(token));
            if (token === this.token) this.invitation.set(invitation);
        } catch (error: unknown) {
            if (token === this.token)
                this.error.set(
                    staffErrorMessage(error, 'Die Einladung konnte nicht geladen werden.'),
                );
        }
    }
}
