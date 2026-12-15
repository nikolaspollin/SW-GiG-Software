import {
    afterNextRender,
    Component,
    computed,
    ElementRef,
    inject,
    Injector,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom, type Observable } from 'rxjs';
import { CategoryApi } from '../categories/api/category-api';
import type { CategoryResponse } from '../categories/api/category-models';
import { STATUS_LABELS } from '../shared/lifecycle-status';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import { ManagementPage } from '../shared/management/management-page';
import { MenuApi, menuCategoryErrorMessage, menuErrorMessage } from './api/menu-api';
import type {
    MenuCategoryRequest,
    MenuCategoryResponse,
    MenuCategoryUpdateRequest,
} from './api/menu-category-models';
import {
    endsNextDay,
    formatServingDays,
    formatTime,
    MenuRequest,
    MenuResponse,
} from './api/menu-models';
import { MenuEditor } from './editor/menu-editor';
import { MenuCategoryEditor } from './category-editor/menu-category-editor';

interface AssignmentList {
    entries: readonly MenuCategoryResponse[];
    loading: boolean;
    error: string;
}

const emptyAssignmentList: AssignmentList = { entries: [], loading: false, error: '' };

// Supplies menu-specific rules and presentation to the shared management workflow.
@Component({
    selector: 'app-menu-page',
    imports: [MenuEditor, MenuCategoryEditor, DeleteDialog],
    templateUrl: './menu-page.html',
    styleUrls: ['../shared/styles/management-page.css', './menu-page.css'],
})
export class MenuPage extends ManagementPage<MenuResponse, MenuRequest> {
    protected override readonly api = inject(MenuApi);
    protected override readonly errorMessage = menuErrorMessage;
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    private readonly categoryEditor = viewChild(MenuCategoryEditor);
    private readonly categoryApi = inject(CategoryApi);
    private readonly viewInjector = inject(Injector);
    // Expanded lists need to be updated on page refresh
    private readonly expandedCategoryLists = new Set<string>();
    private assignmentEditorTrigger: HTMLElement | null = null;

    protected override readonly loadError =
        'Die Menüs konnten nicht geladen werden. Bitte versuche es erneut.';
    protected override readonly editLoadError =
        'Das Menü konnte nicht zum Bearbeiten geladen werden.';
    protected override readonly editBlockedError =
        'Dieses Menü wurde inzwischen archiviert und kann nicht mehr bearbeitet werden.';
    protected override readonly saveFailedError =
        'Das Menü konnte nicht gespeichert werden. Deine Eingaben bleiben erhalten.';
    protected override readonly deleteFailedError =
        'Das Menü konnte nicht gelöscht werden. Bitte versuche es erneut.';

    readonly menuList = computed(() =>
        [...(this.items() ?? [])].sort((a, b) => a.name.localeCompare(b.name, 'de')),
    );
    // Provide functionality for UI page.
    readonly statusLabels = STATUS_LABELS;
    readonly formatServingDays = formatServingDays;
    readonly formatTime = formatTime;
    readonly endsNextDay = endsNextDay;

    // Assignment storage
    protected readonly assignmentLists = signal<Record<string, AssignmentList | undefined>>({});
    // Menu currently opened for category management
    protected readonly assignmentEditor = signal<MenuResponse | null>(null);
    protected readonly categoryCatalog = signal<readonly CategoryResponse[]>([]);
    private readonly catalogLoading = signal(false);
    private readonly catalogError = signal('');
    protected readonly assignmentBusy = signal(false);
    protected readonly assignmentError = signal('');
    protected readonly pendingAssignmentRemoval = signal<MenuCategoryResponse | null>(null);
    protected readonly removalError = signal('');

    // Computes assignments of the menu currently opened in the editor
    private readonly editorAssignments = computed(() => {
        const menu = this.assignmentEditor();
        return (menu && this.assignmentLists()[menu.id]) || emptyAssignmentList;
    });
    protected readonly assignmentEntries = computed(() => this.editorAssignments().entries);
    protected readonly assignmentLoading = computed(
        () => this.catalogLoading() || this.editorAssignments().loading,
    );
    protected readonly assignmentLoadError = computed(
        () => this.editorAssignments().error || this.catalogError(),
    );

    override reload() {
        return this.runWithBusyState(
            () =>
                this.executeRequest(
                    this.api.list(),
                    (menus) => this.items.set(menus),
                    this.loadError,
                ),
            true,
        );
    }

    protected async refreshOverview() {
        await this.reload();

        if (this.destroyRef.destroyed)
            return;

        const menus = this.items() ?? [];

        // Load assignments for menus, whose categories are currently expanded
        for (const id of this.expandedCategoryLists) {
            if (menus.some((menu) => menu.id === id))
                void this.loadAssignments(id);
        }
    }

    protected toggleCategoryList(menuId: string, event: Event) {
        if (!(event.currentTarget as HTMLDetailsElement).open) {
            this.expandedCategoryLists.delete(menuId);
            return;
        }

        this.expandedCategoryLists.add(menuId);
        // The open editor already has the current list, including any saved changes.
        // Only load the assignments if it's not already opened in the editor
        if (this.assignmentEditor()?.id !== menuId)
            void this.loadAssignments(menuId);
    }

    protected async loadAssignments(menuId: string) {
        const previous = this.assignmentLists()[menuId] ?? emptyAssignmentList;

        // Don't load if loading is already in progress
        if (previous.loading || (this.assignmentEditor()?.id === menuId && this.assignmentBusy()))
            return;

        // Update record state of the current target menu
        this.setAssignmentList(menuId, { ...previous, loading: true, error: '' });

        try {
            const entries = await this.request(this.api.listCategories(menuId));

            // Load actual backend values into model state
            if (!this.destroyRef.destroyed)
                this.setAssignmentList(menuId, { entries, loading: false, error: '' });
        } catch (error: unknown) {
            if (!this.destroyRef.destroyed) {
                this.setAssignmentList(menuId, {
                    ...previous,
                    loading: false,
                    error: menuCategoryErrorMessage(
                        error,
                        'Die Zuordnungen konnten nicht geladen werden.',
                    ),
                });
            }
        }
    }

    // Opens editor and triggers reload of assignments & available categories
    protected openAssignmentEditor(menu: MenuResponse, event: Event) {
        if (this.busy() || this.editor() || this.assignmentEditor() || !this.canEdit(menu))
            return;

        this.assignmentEditorTrigger = event.currentTarget as HTMLElement;
        this.assignmentError.set('');
        this.message.set('');
        this.assignmentEditor.set(menu);

        this.reloadAssignmentEditor();
    }

    protected closeAssignmentEditor() {
        if (this.assignmentBusy() || this.pendingAssignmentRemoval())
            return;

        this.assignmentEditor.set(null);

        afterNextRender(
            () => {
                if (this.assignmentEditorTrigger?.isConnected)
                    this.assignmentEditorTrigger.focus();
            },
            { injector: this.viewInjector },
        );
    }

    // Fetch already assigned categories of the menu as well as available ones
    protected reloadAssignmentEditor() {
        const menu = this.assignmentEditor();

        if (!menu || this.assignmentBusy())
            return;

        this.assignmentError.set('');
        void this.loadAssignments(menu.id);
        void this.loadCatalog();
    }

    // Fetch available categories for the menu
    private async loadCatalog() {
        if (this.catalogLoading())
            return;

        this.catalogLoading.set(true);
        this.catalogError.set('');

        try {
            // Load and update category model state
            const categories = await this.request(this.categoryApi.list());

            if (!this.destroyRef.destroyed)
                this.categoryCatalog.set(categories);
        } catch (error: unknown) {
            if (!this.destroyRef.destroyed) {
                this.catalogError.set(
                    menuCategoryErrorMessage(
                        error,
                        'Die verfügbaren Kategorien konnten nicht geladen werden.',
                    ),
                );
            }
        } finally {
            if (!this.destroyRef.destroyed)
                this.catalogLoading.set(false);
        }
    }

    // Category Editor Output

    protected addAssignments(requests: MenuCategoryRequest[]) {
        const menu = this.assignmentEditor();

        if (!menu)
            return;

        // Wraps api call and sets page signals
        void this.saveAssignmentChange(
            menu.id,
            this.api.addCategories(menu.id, requests),
            'Kategorien wurden zugeordnet.',
            () => {
                this.categoryEditor()?.resetAddForm();
                this.focusAssignmentHeading();
            },
        );
    }

    protected updateAssignment(change: {
        assignmentId: string;
        request: MenuCategoryUpdateRequest;
    }) {
        const menu = this.assignmentEditor();

        if (!menu)
            return;

        void this.saveAssignmentChange(
            menu.id,
            this.api.updateCategory(menu.id, change.assignmentId, change.request),
            'Die Zuordnung wurde gespeichert.',
            () => this.categoryEditor()?.resetEditForm(),
        );
    }

    protected requestAssignmentRemoval(assignment: MenuCategoryResponse) {
        if (this.assignmentBusy() || !this.assignmentEditor())
            return;

        this.removalError.set('');
        this.pendingAssignmentRemoval.set(assignment);
    }

    // Assignment Deletion Dialog

    protected cancelAssignmentRemoval() {
        if (this.assignmentBusy())
            return;

        this.pendingAssignmentRemoval.set(null);
    }

    protected confirmAssignmentRemoval() {
        const menu = this.assignmentEditor();
        const assignment = this.pendingAssignmentRemoval();

        if (!menu || !assignment)
            return;

        void this.saveAssignmentChange(
            menu.id,
            this.api.removeCategory(menu.id, assignment.id),
            'Die Zuordnung wurde entfernt.',
            () => {
                this.pendingAssignmentRemoval.set(null);
                this.focusAssignmentHeading();
            },
            this.removalError,
        );
    }

    // Wrapper for api call, signal setting & error handling
    private async saveAssignmentChange(
        menuId: string,
        request: Observable<unknown>,
        message: string,
        onSaved: () => void,
        errorTarget = this.assignmentError,
    ) {
        if (this.assignmentBusy() || this.assignmentLoading() || this.assignmentLoadError())
            return;

        this.assignmentBusy.set(true);
        errorTarget.set('');
        this.message.set('');

        try {
            await this.request(request);
        } catch (error: unknown) {
            if (!this.destroyRef.destroyed) {
                errorTarget.set(
                    menuCategoryErrorMessage(
                        error,
                        'Die Änderung konnte nicht gespeichert werden.',
                    ),
                );
            }
            return;
        } finally {
            if (!this.destroyRef.destroyed)
                this.assignmentBusy.set(false);
        }

        if (this.destroyRef.destroyed)
            return;

        onSaved();
        this.message.set(message);

        // The write has committed. A failed refresh belongs to the list's load error.
        // Updates assignments record of the current menu, which is a signal
        // UI elements are linked to the signal, therefore ui will be updated automatically
        await this.loadAssignments(menuId);
    }

    private focusAssignmentHeading() {
        afterNextRender(() => this.categoryEditor()?.focusHeading(), {
            injector: this.viewInjector,
        });
    }

    private setAssignmentList(menuId: string, state: AssignmentList) {
        this.assignmentLists.update((lists) => ({ ...lists, [menuId]: state }));
    }

    // Small helper to handle page destruction
    private request<T>(request: Observable<T>): Promise<T> {
        return firstValueFrom(request.pipe(takeUntilDestroyed(this.destroyRef)));
    }

    protected override canEdit(menu: MenuResponse): boolean {
        return menu.lifecycleStatus !== 'ARCHIVED';
    }

    protected override applyDeletion(menu: MenuResponse): void {
        // DELETE archives rather than removes the menu.
        this.replace({ ...menu, lifecycleStatus: 'ARCHIVED' });
    }

    protected override saveSuccessMessage(menu: MenuResponse): string {
        return `Das Menü „${menu.name}“ wurde gespeichert.`;
    }

    protected override deleteSuccessMessage(menu: MenuResponse): string {
        return `Das Menü „${menu.name}“ wurde gelöscht und als archiviert gekennzeichnet.`;
    }

    protected override focusHeading(): void {
        this.heading().nativeElement.focus();
    }
}
