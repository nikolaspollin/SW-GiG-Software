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
import { form, FormField, maxLength } from '@angular/forms/signals';
import { catchError, firstValueFrom, forkJoin, map, Observable, of } from 'rxjs';
import { CategoryApi } from '../categories/api/category-api';
import { Pagination } from '../shared/management/pagination';
import {
    PreparationApi,
    preparationErrorMessage,
    RoutingRule,
    RuleFields,
    Station,
    StationDetails,
    StationFields,
    StationFilters,
    StationOptions,
    StationPage,
} from './preparation-api';
import { PreparationStationEditor } from './preparation-station-editor';

const EMPTY_FILTERS: StationFilters = { name: '', type: '', active: '', targetId: '' };

@Component({
    selector: 'app-preparation-stations-page',
    imports: [Pagination, FormField, PreparationStationEditor],
    templateUrl: './preparation-stations-page.html',
    styleUrl: '../shared/styles/management-page.css',
    styles: '.filters label, .filters select { min-width: 0; max-width: 100%; }',
})
export class PreparationStationsPage {
    private readonly api = inject(PreparationApi);
    private readonly categoryApi = inject(CategoryApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly stationEditor = viewChild(PreparationStationEditor);
    private readonly newStationButton =
        viewChild.required<ElementRef<HTMLButtonElement>>('newStationButton');
    private appliedFilters = EMPTY_FILTERS;
    private editorTrigger: HTMLElement | null = null;

    readonly stationTypes = { KITCHEN: 'Küche', BAR: 'Schänke' };
    readonly results = signal<StationPage | null>(null);
    readonly options = signal<StationOptions>({ CATEGORY: null, PRODUCT: null, staff: null });
    readonly editor = signal<{ station: Station | null; routingRules: RoutingRule[] } | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly message = signal('');

    readonly filters = signal<StationFilters>(EMPTY_FILTERS);
    readonly filterForm = form(this.filters, (path) => maxLength(path.name, 120));

    ngOnInit() {
        this.refresh();
    }

    refresh() {
        forkJoin({
            CATEGORY: this.categoryApi.list().pipe(
                map((categories) =>
                    categories
                        .map((c) => ({
                            id: c.id,
                            label: `${c.displayName} (${c.internalName})`,
                            archived: c.lifecycleStatus === 'ARCHIVED',
                        }))
                        .sort((a, b) => a.label.localeCompare(b.label, 'de')),
                ),
                catchError(() => of(null)),
            ),
            PRODUCT: this.api.productOptions().pipe(catchError(() => of(null))),
            staff: this.api.staffOptions().pipe(catchError(() => of(null))),
        })
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((options) => this.options.set(options));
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
            'Die Stationen konnten nicht geladen werden.',
        );
    }

    newStation(event: Event) {
        this.openEditor(null, event.currentTarget as HTMLElement);
    }

    async editStation(id: string, event: Event) {
        const trigger = event.currentTarget as HTMLElement;
        await this.run(
            this.api.getStation(id),
            (details) => this.openEditor(details, trigger),
            'Die Station konnte nicht geladen werden.',
        );
    }

    closeEditor() {
        this.editor.set(null);
        this.error.set('');
        const trigger = this.editorTrigger;
        afterNextRender(
            () => {
                if (trigger?.isConnected && !trigger.matches(':disabled')) trigger.focus();
                else this.newStationButton().nativeElement.focus();
            },
            { injector: this.injector },
        );
    }

    async saveStation(fields: StationFields) {
        const current = this.editor();
        if (!current) return;

        const saved = await this.run(
            this.api.saveStation(fields, current.station?.id ?? null),
            (station) => {
                const staffIds = fields.staffIds ?? current.station?.staffIds;
                this.editor.set({ ...current, station: { ...station, staffIds } });
            },
            'Die Station konnte nicht gespeichert werden.',
        );
        if (saved) {
            await this.load();
            if (!this.destroyRef.destroyed)
                this.message.set(`Station „${fields.name}“ gespeichert.`);
        }
    }

    async saveRule({ fields, id }: { fields: RuleFields; id: string | null }) {
        const current = this.editor();
        if (!current?.station) return;

        const saved = await this.run(
            this.api.saveRule(fields, current.station.id, id),
            (rule) => {
                const routingRules = current.routingRules.filter((entry) => entry.id !== rule.id);
                this.editor.set({ ...current, routingRules: [...routingRules, rule] });
                this.stationEditor()?.resetRule();
            },
            'Die Zuordnung konnte nicht gespeichert werden.',
        );
        if (saved) {
            if (this.appliedFilters.targetId) await this.load();
            this.message.set('Zuordnung gespeichert.');
        }
    }

    async removeRule(id: string) {
        const current = this.editor();
        if (!current) return;

        const removed = await this.run(
            this.api.deleteRule(id),
            () => {
                this.editor.set({
                    ...current,
                    routingRules: current.routingRules.filter((rule) => rule.id !== id),
                });
                this.stationEditor()?.resetRule(id);
            },
            'Die Zuordnung konnte nicht entfernt werden.',
        );
        if (removed) {
            if (this.appliedFilters.targetId) await this.load();
            this.message.set('Zuordnung entfernt.');
        }
    }

    private openEditor(details: StationDetails | null, trigger: HTMLElement) {
        this.editorTrigger = trigger;
        this.message.set('');
        this.error.set('');
        this.editor.set({
            station: details ? { ...details.station, staffIds: details.staffIds } : null,
            routingRules: details?.routingRules ?? [],
        });
        this.stationEditor()?.resetRule();
        afterNextRender(() => this.stationEditor()?.focusHeading(), { injector: this.injector });
    }

    private async run<T>(request: Observable<T>, apply: (result: T) => void, fallback: string) {
        if (this.busy()) return false;
        this.busy.set(true);
        this.error.set('');
        this.message.set('');
        try {
            const result = await firstValueFrom(request.pipe(takeUntilDestroyed(this.destroyRef)));
            if (this.destroyRef.destroyed) return false;
            apply(result);
            return true;
        } catch (error: unknown) {
            if (!this.destroyRef.destroyed)
                this.error.set(preparationErrorMessage(error, fallback));
            return false;
        } finally {
            if (!this.destroyRef.destroyed) this.busy.set(false);
        }
    }
}
