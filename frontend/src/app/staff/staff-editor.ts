import { Component, ElementRef, input, linkedSignal, output, viewChild } from '@angular/core';
import { email, form, FormField, maxLength, required, validate } from '@angular/forms/signals';
import type { StaffRole } from '../auth/auth-models';
import {
    ROLE_LABELS,
    STAFF_ROLES,
    type StaffCreateFields,
    type StaffFields,
    type StaffMember,
} from './staff-api';

interface StaffFormValues {
    name: string;
    email: string;
    initialPassword: string;
    active: boolean;
    procurementContact: boolean;
    // Checkboxes need one boolean per role; the request gets a plain list again.
    roles: Record<StaffRole, boolean>;
}

function toFormValues(member: StaffMember | null): StaffFormValues {
    const roles = { MANAGER: false, SERVICE: false, KITCHEN: false, BAR: false };
    for (const role of member?.roles ?? []) roles[role] = true;
    return {
        name: member?.name ?? '',
        email: member?.email ?? '',
        initialPassword: '',
        active: member?.active ?? true,
        procurementContact: member?.procurementContact ?? false,
        roles,
    };
}

/** Form to create a staff account or to edit name, email, status and roles of an existing one. */
@Component({
    selector: 'app-staff-editor',
    imports: [FormField],
    templateUrl: './staff-editor.html',
    styleUrls: [
        '../shared/styles/management-editor.css',
        '../shared/styles/management-actions.css',
        './staff-editor.css',
    ],
})
export class StaffEditor {
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    readonly initial = input<StaffMember | null>(null);
    readonly busy = input(false);
    readonly serverError = input('');
    readonly created = output<StaffCreateFields>();
    readonly updated = output<StaffFields>();
    readonly cancelled = output<void>();

    readonly roles = STAFF_ROLES;
    readonly roleLabels = ROLE_LABELS;
    readonly values = linkedSignal(() => toFormValues(this.initial()));
    readonly staffForm = form(this.values, (path) => {
        required(path.name);
        maxLength(path.name, 120);
        validate(path.name, ({ value }) => (value().trim() ? null : { kind: 'blank' }));
        required(path.email);
        email(path.email);
        maxLength(path.email, 255);
        // Only new accounts get a password here. BCrypt counts bytes, and umlauts take two of them.
        validate(path.initialPassword, ({ value }) => {
            if (this.initial()) return null;
            if (value().length < 8) return { kind: 'passwordTooShort' };
            return new TextEncoder().encode(value()).length > 72 ? { kind: 'passwordTooLong' } : null;
        });
        validate(path.roles, ({ value }) =>
            Object.values(value()).some(Boolean) ? null : { kind: 'noRole' },
        );
    });

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    save(event: Event) {
        event.preventDefault();
        if (this.busy() || this.staffForm().invalid()) return;

        const values = this.values();
        const fields: StaffFields = {
            name: values.name.trim(),
            email: values.email.trim(),
            active: values.active,
            procurementContact: values.procurementContact,
            roles: this.roles.filter((role) => values.roles[role]),
        };
        if (this.initial()) this.updated.emit(fields);
        else this.created.emit({ ...fields, initialPassword: values.initialPassword });
    }
}
