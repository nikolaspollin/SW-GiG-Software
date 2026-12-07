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
import {
    form,
    FormField,
    maxLength,
    min,
    pattern,
    required,
    validate,
} from '@angular/forms/signals';
import { firstValueFrom, Observable } from 'rxjs';
import {
    PreparationApi,
    preparationErrorMessage,
    RoutingRule,
    RuleFields,
    StationDetails,
    StationFields,
    StationFilters,
    StationPage,
} from './preparation-api';

const EMPTY_FILTERS: StationFilters = { name: '', type: '', active: '', targetId: '' };
const UUID_PATTERN = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const NEW_STATION: StationFields = {
    name: '',
    type: 'KITCHEN',
    active: true,
    acceptingOrders: true,
    capacity: 1,
};
const NEW_RULE: RuleFields = { targetType: 'PRODUCT', targetId: '', active: true };

@Component({
    selector: 'app-preparation-stations-page',
    imports: [FormField],
    templateUrl: './preparation-stations-page.html',
    styleUrl: './preparation-stations-page.css',
})
export class PreparationStationsPage {
    private readonly api = inject(PreparationApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly editorHeading = viewChild<ElementRef<HTMLElement>>('editorHeading');
    private readonly newStationButton =
        viewChild.required<ElementRef<HTMLButtonElement>>('newStationButton');
    private appliedFilters = EMPTY_FILTERS;
    private editorTrigger: HTMLElement | null = null;

    readonly stationTypes = { KITCHEN: 'Küche', BAR: 'Schänke' };
    readonly targets = { PRODUCT: 'Produkt', CATEGORY: 'Kategorie' };
    readonly results = signal<StationPage | null>(null);
    readonly editor = signal<{ id: string | null; routingRules: RoutingRule[] } | null>(null);
    readonly editingRule = signal<string | null>(null);
    readonly busy = signal(false);
    readonly error = signal('');
    readonly message = signal('');

    readonly filters = signal<StationFilters>(EMPTY_FILTERS);
    readonly filterForm = form(this.filters, (path) => {
        maxLength(path.name, 120);
        pattern(path.targetId, UUID_PATTERN);
    });
    readonly stationValues = signal<StationFields>(NEW_STATION);
    readonly stationForm = form(this.stationValues, (path) => {
        required(path.name);
        maxLength(path.name, 120);
        validate(path.name, ({ value }) => (value().trim() ? null : { kind: 'blank' }));
        required(path.capacity);
        min(path.capacity, 1);
        validate(path.capacity, ({ value }) =>
            Number.isInteger(value()) ? null : { kind: 'integer' },
        );
    });
    readonly ruleValues = signal<RuleFields>(NEW_RULE);
    readonly ruleForm = form(this.ruleValues, (path) => {
        required(path.targetId);
        pattern(path.targetId, UUID_PATTERN);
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

    async saveStation(event: Event) {
        event.preventDefault();
        const current = this.editor();
        if (!current || this.stationForm().invalid()) return;

        const fields = this.stationValues();
        const saved = await this.run(
            this.api.saveStation({ ...fields, name: fields.name.trim() }, current.id),
            (station) => {
                const { id, ...values } = station;
                this.stationValues.set(values);
                this.editor.set({ ...current, id });
            },
            'Die Station konnte nicht gespeichert werden.',
        );
        if (saved) {
            await this.load();
            if (!this.destroyRef.destroyed)
                this.message.set(`Station „${fields.name.trim()}“ gespeichert.`);
        }
    }

    editRule(rule: RoutingRule) {
        const { targetType, targetId, active } = rule;
        this.ruleValues.set({ targetType, targetId, active });
        this.editingRule.set(rule.id);
        this.error.set('');
    }

    resetRule() {
        this.ruleForm().reset(NEW_RULE);
        this.editingRule.set(null);
        this.error.set('');
    }

    async saveRule(event: Event) {
        event.preventDefault();
        const current = this.editor();
        if (!current?.id || this.ruleForm().invalid()) return;

        await this.run(
            this.api.saveRule(this.ruleValues(), current.id, this.editingRule()),
            (rule) => {
                const routingRules = current.routingRules.filter((entry) => entry.id !== rule.id);
                this.editor.set({ ...current, routingRules: [...routingRules, rule] });
                this.resetRule();
                this.message.set('Zuordnung gespeichert.');
            },
            'Die Zuordnung konnte nicht gespeichert werden.',
        );
    }

    async removeRule(id: string) {
        const current = this.editor();
        if (!current) return;

        await this.run(
            this.api.deleteRule(id),
            () => {
                this.editor.set({
                    ...current,
                    routingRules: current.routingRules.filter((rule) => rule.id !== id),
                });
                if (this.editingRule() === id) this.resetRule();
                this.message.set('Zuordnung entfernt.');
            },
            'Die Zuordnung konnte nicht entfernt werden.',
        );
    }

    private openEditor(details: StationDetails | null, trigger: HTMLElement) {
        this.editorTrigger = trigger;
        this.message.set('');
        this.error.set('');
        const { id, ...fields } = details?.station ?? { id: null, ...NEW_STATION };
        this.stationForm().reset(fields);
        this.editor.set({ id, routingRules: details?.routingRules ?? [] });
        this.resetRule();
        afterNextRender(() => this.editorHeading()?.nativeElement.focus(), {
            injector: this.injector,
        });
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
