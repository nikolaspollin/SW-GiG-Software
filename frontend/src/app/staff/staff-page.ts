import {
    afterNextRender,
    Component,
    DestroyRef,
    ElementRef,
    inject,
    Injector,
    signal,
    viewChild,
    type OnInit,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { form, FormField, maxLength } from '@angular/forms/signals';
import { firstValueFrom, of, switchMap, type Observable } from 'rxjs';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import {
    INVITATION_LABELS,
    ROLE_LABELS,
    STAFF_ROLES,
    StaffApi,
    staffErrorMessage,
    type StaffFields,
    type StaffFilters,
    type StaffMember,
    type StaffPage as StaffResultPage,
} from './staff-api';
import { StaffEditor } from './staff-editor';

const EMPTY_FILTERS: StaffFilters = { name: '', role: '', active: '' };

function inviteMessage(member: StaffMember): string {
    return member.invitation === 'SENT'
        ? `Die Einladung wurde an ${member.email} gesendet.`
        : 'Die Einladung konnte nicht gesendet werden. Versuche es mit „Einladung senden“ noch einmal.';
}

// Someone without a password always needs to know what happens with the invitation.
function saveMessage(member: StaffMember): string {
    if (!member.invitation) return 'Person gespeichert.';
    if (!member.active)
        return 'Person gespeichert. Sende die Einladung, sobald das Konto aktiv ist.';
    return `Person gespeichert. ${member.invitation === 'SENT' ? 'Die Einladung ist unterwegs.' : 'Sende die Einladung mit „Einladung senden“.'}`;
}

/** Manager page to search, create, edit and deactivate staff accounts. */
@Component({
    selector: 'app-staff-page',
    imports: [FormField, StaffEditor, DeleteDialog],
    templateUrl: './staff-page.html',
    styleUrls: ['../shared/styles/management-page.css', './staff-page.css'],
})
export class StaffPage implements OnInit {
    private readonly api = inject(StaffApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly staffEditor = viewChild(StaffEditor);
    private readonly newStaffButton =
        viewChild.required<ElementRef<HTMLButtonElement>>('newStaffButton');
    // Paging keeps the last submitted filters, not what is typed but not yet searched.
    private appliedFilters = EMPTY_FILTERS;
    private editorTrigger: HTMLElement | null = null;

    readonly roles = STAFF_ROLES;
    readonly roleLabels = ROLE_LABELS;
    readonly invitationLabels = INVITATION_LABELS;
    readonly results = signal<StaffResultPage | null>(null);
    readonly editor = signal<{ member: StaffMember | null } | null>(null);
    readonly pendingDeactivation = signal<StaffMember | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly deactivateError = signal('');
    readonly message = signal('');

    readonly filters = signal<StaffFilters>(EMPTY_FILTERS);
    readonly filterForm = form(this.filters, (path) => {
        maxLength(path.name, 120);
    });

    ngOnInit() {
        void this.load();
    }

    search(event: Event) {
        event.preventDefault();
        if (this.filterForm().valid()) void this.load(0, this.filters());
    }

    async load(page = 0, filters = this.appliedFilters) {
        await this.run(
            this.fetchStaff(filters, page),
            (results) => {
                this.appliedFilters = filters;
                this.results.set(results);
            },
            'Das Personal konnte nicht geladen werden.',
        );
    }

    roleNames(member: StaffMember) {
        return member.roles.map((role) => this.roleLabels[role]).join(', ');
    }

    newStaff(event: Event) {
        this.openEditor(null, event.currentTarget as HTMLElement);
    }

    async editStaff(id: string, event: Event) {
        const trigger = event.currentTarget as HTMLElement;
        // Reload the person so the form starts from the current values and version.
        await this.run(
            this.api.get(id),
            (member) => this.openEditor(member, trigger),
            'Die Person konnte nicht geladen werden.',
        );
    }

    closeEditor() {
        this.editor.set(null);
        this.error.set('');
        this.restoreFocus(this.editorTrigger);
    }

    async save(fields: StaffFields) {
        const member = this.editor()?.member;
        const request = member
            ? this.api.update(member.id, member.version, fields)
            : this.api.create(fields);
        let saved: StaffMember | null = null;
        await this.run(
            request,
            (result) => {
                saved = result;
                this.editor.set(null);
            },
            'Die Person konnte nicht gespeichert werden.',
        );
        if (saved) await this.reloadWith(saveMessage(saved), this.editorTrigger);
    }

    async inviteAgain(member: StaffMember, event: Event) {
        const trigger = event.currentTarget as HTMLElement;
        let invited: StaffMember | null = null;
        await this.run(
            this.api.inviteAgain(member.id),
            (result) => (invited = result),
            'Die Einladung konnte nicht gesendet werden.',
        );
        if (invited) await this.reloadWith(inviteMessage(invited), trigger);
    }

    requestDeactivation(member: StaffMember) {
        if (this.busy()) return;
        this.deactivateError.set('');
        this.pendingDeactivation.set(member);
    }

    cancelDeactivation() {
        if (this.busy()) return;
        this.pendingDeactivation.set(null);
        this.deactivateError.set('');
    }

    async confirmDeactivation() {
        const member = this.pendingDeactivation();
        if (!member) return;

        const done = await this.run(
            this.api.deactivate(member.id),
            () => this.pendingDeactivation.set(null),
            'Die Person konnte nicht deaktiviert werden.',
            this.deactivateError,
        );
        if (done) {
            if (this.editor()?.member?.id === member.id) this.editor.set(null);
            await this.reloadWith(`„${member.name}“ wurde deaktiviert.`, null);
        }
    }

    private fetchStaff(filters: StaffFilters, page: number): Observable<StaffResultPage> {
        return this.api.list(filters, page).pipe(
            // Deactivating or editing someone can remove the last entry of a page, so the requested page can be gone.
            switchMap((result) =>
                page > 0 && page >= result.page.totalPages
                    ? this.api.list(filters, Math.max(0, result.page.totalPages - 1))
                    : of(result),
            ),
        );
    }

    // Loading clears the message, so it is set afterwards.
    private async reloadWith(message: string, focus: HTMLElement | null) {
        await this.load(this.results()?.page.number ?? 0);
        if (!this.destroyRef.destroyed) {
            this.message.set(message);
            this.restoreFocus(focus);
        }
    }

    private openEditor(member: StaffMember | null, trigger: HTMLElement) {
        this.editorTrigger = trigger;
        this.message.set('');
        this.error.set('');
        this.editor.set({ member });
        afterNextRender(() => this.staffEditor()?.focusHeading(), { injector: this.injector });
    }

    private restoreFocus(trigger: HTMLElement | null) {
        afterNextRender(
            () => {
                if (trigger?.isConnected && !trigger.matches(':disabled')) trigger.focus();
                else this.newStaffButton().nativeElement.focus();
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
            if (!this.destroyRef.destroyed) target.set(staffErrorMessage(error, fallback));
            return false;
        } finally {
            if (!this.destroyRef.destroyed) this.busy.set(false);
        }
    }
}
