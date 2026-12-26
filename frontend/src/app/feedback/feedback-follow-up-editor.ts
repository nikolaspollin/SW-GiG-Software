import { Component, ElementRef, input, linkedSignal, output, viewChild } from '@angular/core';
import { form, FormField, maxLength, required, validate } from '@angular/forms/signals';
import {
    Assignee,
    FOLLOW_UP_STATUS,
    FollowUp,
    FollowUpInput,
    ManagedFeedback,
    OpenFollowUpStatus,
} from './feedback-admin-api';

interface FollowUpFormValues {
    assigneeId: string;
    status: OpenFollowUpStatus;
    dueDate: string;
    note: string;
}

function toFormValues(followUp: FollowUp | null, assignees: Assignee[]): FollowUpFormValues {
    const status = followUp?.status;
    return {
        assigneeId: followUp?.assigneeId ?? assignees[0]?.id ?? '',
        status: status && status !== 'CANCELLED' ? status : 'OPEN',
        dueDate: followUp?.dueDate ?? '',
        note: followUp?.note ?? '',
    };
}

/** Form to create or edit a follow-up action for a feedback entry. */
@Component({
    selector: 'app-feedback-follow-up-editor',
    imports: [FormField],
    templateUrl: './feedback-follow-up-editor.html',
    styleUrls: [
        '../shared/styles/management-editor.css',
        '../shared/styles/management-actions.css',
        './feedback-follow-up-editor.css',
    ],
})
export class FeedbackFollowUpEditor {
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    readonly feedback = input.required<ManagedFeedback>();
    readonly followUp = input<FollowUp | null>(null);
    readonly assignees = input.required<Assignee[]>();
    readonly busy = input(false);
    readonly serverError = input('');
    readonly saved = output<FollowUpInput>();
    readonly cancelled = output<void>();

    readonly statuses: OpenFollowUpStatus[] = ['OPEN', 'IN_PROGRESS', 'DONE'];
    readonly statusLabels = FOLLOW_UP_STATUS;

    readonly values = linkedSignal(() => toFormValues(this.followUp(), this.assignees()));
    readonly followUpForm = form(this.values, (path) => {
        required(path.assigneeId);
        validate(path.assigneeId, ({ value }) =>
            this.assignees().some((assignee) => assignee.id === value())
                ? null
                : { kind: 'assignee' },
        );
        required(path.dueDate);
        validate(path.dueDate, ({ value }) =>
            /^\d{4}-\d{2}-\d{2}$/.test(value()) ? null : { kind: 'date' },
        );
        required(path.note);
        validate(path.note, ({ value }) => (value().trim() ? null : { kind: 'blank' }));
        maxLength(path.note, 500);
    });

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    save(event: Event) {
        event.preventDefault();
        if (this.busy() || this.followUpForm().invalid()) return;
        const values = this.values();
        this.saved.emit({
            assigneeId: values.assigneeId,
            status: values.status,
            dueDate: values.dueDate,
            note: values.note.trim(),
        });
    }
}
