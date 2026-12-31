import { Component, computed, ElementRef, inject, viewChild } from '@angular/core';
import { DeleteDialog } from '../shared/management/delete-dialog/delete-dialog';
import { ManagementPage } from '../shared/management/management-page';
import { AllergenEditor } from './allergen-editor';
import { AllergenApi, allergenErrorMessage } from './api/allergen-api';
import type { Allergen, AllergenRequest } from './api/allergen-models';

@Component({
    selector: 'app-allergen-page',
    imports: [AllergenEditor, DeleteDialog],
    templateUrl: './allergen-page.html',
    styleUrl: '../shared/styles/management-page.css',
})
export class AllergenPage extends ManagementPage<Allergen, AllergenRequest> {
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    protected override readonly api = inject(AllergenApi);
    protected override readonly errorMessage = allergenErrorMessage;
    protected override readonly loadError = 'Die Allergene konnten nicht geladen werden.';
    protected override readonly editLoadError = 'Das Allergen konnte nicht geladen werden.';
    protected override readonly editBlockedError = this.editLoadError;
    protected override readonly saveFailedError = 'Das Allergen konnte nicht gespeichert werden.';
    protected override readonly deleteFailedError = 'Das Allergen konnte nicht gelöscht werden.';

    // Sorted view of provided allergens
    readonly allergenList = computed(() =>
        [...(this.items() ?? [])].sort((a, b) => a.name.localeCompare(b.name, 'de')),
    );

    override async reload() {
        await this.runWithBusyState(
            () =>
                this.executeRequest(
                    this.api.list(),
                    (allergens) => this.items.set(allergens),
                    this.loadError,
                ),
            true,
        );
    }

    protected override canEdit(): boolean {
        return true;
    }

    protected override applyDeletion(allergen: Allergen): void {
        this.items.update((items) => items?.filter((item) => item.id !== allergen.id) ?? []);
    }

    protected override saveSuccessMessage(allergen: Allergen): string {
        return `Das Allergen „${allergen.name}“ wurde gespeichert.`;
    }

    protected override deleteSuccessMessage(allergen: Allergen): string {
        return `Das Allergen „${allergen.name}“ wurde gelöscht.`;
    }

    protected override focusHeading(): void {
        this.heading().nativeElement.focus();
    }
}
