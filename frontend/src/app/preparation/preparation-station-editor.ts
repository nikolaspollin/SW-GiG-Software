import {
    Component,
    computed,
    ElementRef,
    input,
    linkedSignal,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { form, FormField, maxLength, min, required, validate } from '@angular/forms/signals';
import { RoutingRule, RuleFields, Station, StationFields, StationOptions } from './preparation-api';

const NEW_STATION: StationFields = {
    name: '',
    type: 'KITCHEN',
    active: true,
    acceptingOrders: true,
    capacity: 1,
};
const NEW_RULE: RuleFields = { targetType: 'CATEGORY', targetId: '', active: true };

@Component({
    selector: 'app-preparation-station-editor',
    imports: [FormField],
    templateUrl: './preparation-station-editor.html',
    styleUrls: [
        '../shared/styles/management-editor.css',
        '../shared/styles/management-actions.css',
        './preparation-station-editor.css',
    ],
})
export class PreparationStationEditor {
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    readonly initial = input<Station | null>(null);
    readonly rules = input<RoutingRule[]>([]);
    readonly options = input.required<StationOptions>();
    readonly busy = input(false);
    readonly serverError = input('');
    readonly saved = output<StationFields>();
    readonly cancelled = output<void>();
    readonly ruleSaved = output<{ fields: RuleFields; id: string | null }>();
    readonly ruleRemoved = output<string>();
    readonly ruleEdited = output<void>();

    readonly editingRule = signal<string | null>(null);
    readonly stationValues = linkedSignal<StationFields>(() => {
        const { name, type, active, acceptingOrders, capacity } = this.initial() ?? NEW_STATION;
        return { name, type, active, acceptingOrders, capacity };
    });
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
    readonly staff = computed(() =>
        this.options().staff?.filter((member) => member.type === this.stationValues().type),
    );
    readonly selectedStaff = linkedSignal(() => this.initial()?.staffIds ?? []);
    readonly ruleValues = signal<RuleFields>(NEW_RULE);
    readonly ruleForm = form(this.ruleValues, (path) => required(path.targetId));
    readonly targetName = computed(() =>
        this.ruleValues().targetType === 'CATEGORY' ? 'Kategorie' : 'Produkt',
    );
    readonly availableOptions = computed(() =>
        this.options()[this.ruleValues().targetType]?.filter((option) => !option.archived),
    );
    readonly missingTarget = computed(() => {
        const rule = this.ruleValues();
        return (
            rule.targetId !== '' &&
            !this.availableOptions()?.some((option) => option.id === rule.targetId)
        );
    });

    focusHeading() {
        this.heading().nativeElement.focus();
    }

    ruleLabel(rule: RuleFields) {
        const option = this.options()[rule.targetType]?.find((entry) => entry.id === rule.targetId);
        if (!option) return 'Nicht verfügbar';
        return option.archived ? option.label + ' · Archiviert' : option.label;
    }

    toggleStaff(id: string) {
        this.selectedStaff.update((ids) =>
            ids.includes(id) ? ids.filter((entry) => entry !== id) : [...ids, id],
        );
    }

    saveStation(event: Event) {
        event.preventDefault();
        if (this.busy() || this.stationForm().invalid()) return;
        const fields = this.stationValues();
        const initial = this.initial();
        const updated = { ...fields, name: fields.name.trim() };
        if (fields.type !== initial?.type || this.selectedStaff() !== initial.staffIds) {
            updated.staffIds = this.staff()
                ?.filter((member) => this.selectedStaff().includes(member.id))
                .map((member) => member.id);
        }
        this.saved.emit(updated);
    }

    editRule(rule: RoutingRule) {
        const { targetType, targetId, active } = rule;
        this.ruleForm().reset({ targetType, targetId, active });
        this.editingRule.set(rule.id);
        this.ruleEdited.emit();
    }

    resetRule(removedId?: string) {
        if (removedId && this.editingRule() !== removedId) return;
        this.ruleForm().reset(NEW_RULE);
        this.editingRule.set(null);
    }

    cancelRuleEdit() {
        this.resetRule();
        this.ruleEdited.emit();
    }

    saveRule(event: Event) {
        event.preventDefault();
        const fields = this.ruleValues();
        if (this.busy() || this.ruleForm().invalid() || (fields.active && this.missingTarget()))
            return;
        this.ruleSaved.emit({ fields, id: this.editingRule() });
    }
}
