import {
    afterRenderEffect,
    Component,
    computed,
    ElementRef,
    input,
    linkedSignal,
    output,
    viewChild,
    type OnDestroy,
} from '@angular/core';
import { email, form, FormField, maxLength, required } from '@angular/forms/signals';

let nextDialogId = 0;

/** Asks for the recipient of a report email and shows whether sending worked. */
@Component({
    selector: 'app-report-send-dialog',
    imports: [FormField],
    templateUrl: './report-send-dialog.html',
    styleUrls: ['./report-send-dialog.css'],
})
export class ReportSendDialog implements OnDestroy {
    readonly open = input(false);
    readonly reportName = input.required<string>();
    readonly busy = input(false);
    readonly error = input('');
    readonly sent = output<string>();
    readonly cancelled = output<void>();

    private readonly id = `report-send-dialog-${nextDialogId++}`;
    readonly titleId = `${this.id}-title`;
    readonly descriptionId = `${this.id}-description`;
    readonly recipientId = `${this.id}-recipient`;
    readonly recipientErrorId = `${this.id}-recipient-error`;
    private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

    // Each opened dialog starts empty; a failed attempt keeps what was typed for a retry.
    readonly values = linkedSignal({
        source: this.open,
        computation: () => ({ recipient: '' }),
    });
    readonly fields = form(this.values, (path) => {
        required(path.recipient);
        email(path.recipient);
        maxLength(path.recipient, 254);
    });
    readonly showError = computed(
        () => this.fields.recipient().touched() && this.fields.recipient().invalid(),
    );

    constructor() {
        afterRenderEffect({
            write: () => {
                const dialog = this.dialog().nativeElement;
                if (this.open() && !dialog.open) dialog.showModal();
                else if (!this.open() && dialog.open) dialog.close();
            },
        });
    }

    send(event: Event) {
        event.preventDefault();
        if (this.busy() || this.fields().invalid()) return;
        this.sent.emit(this.values().recipient.trim());
    }

    cancel(event?: Event) {
        // Escape uses the parent's state and stays blocked while the email is being sent.
        event?.preventDefault();
        if (!this.busy()) this.cancelled.emit();
    }

    ngOnDestroy() {
        const dialog = this.dialog().nativeElement;
        if (dialog.open) dialog.close();
    }
}
