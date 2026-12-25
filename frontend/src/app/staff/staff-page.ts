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
import { firstValueFrom, type Observable } from 'rxjs';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import {
    ROLE_LABELS,
    STAFF_ROLES,
    StaffApi,
    staffErrorMessage,
    type StaffCreateFields,
    type StaffFields,
    type StaffFilters,
    type StaffMember,
    type StaffPage as StaffResultPage,
} from './staff-api';
import { StaffEditor } from './staff-editor';

const EMPTY_FILTERS: StaffFilters = { name: '', role: '', active: '' };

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
            this.api.list(filters, page),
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
        // Reload the person so the form never starts from a stale list entry.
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

    async create(fields: StaffCreateFields) {
        await this.saveWith(this.api.create(fields));
    }

    async update(fields: StaffFields) {
        const member = this.editor()?.member;
        if (member) await this.saveWith(this.api.update(member.id, fields));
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
            await this.load(this.results()?.page.number ?? 0);
            if (!this.destroyRef.destroyed) {
                this.message.set(`„${member.name}“ wurde deaktiviert.`);
                this.restoreFocus(null);
            }
        }
    }

    private async saveWith(request: Observable<StaffMember>) {
        const saved = await this.run(
            request,
            () => this.editor.set(null),
            'Die Person konnte nicht gespeichert werden.',
        );
        if (saved) {
            await this.load(this.results()?.page.number ?? 0);
            if (!this.destroyRef.destroyed) {
                this.message.set('Person gespeichert.');
                this.restoreFocus(this.editorTrigger);
            }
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
