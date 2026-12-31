import {
    afterRenderEffect,
    Component,
    ElementRef,
    input,
    linkedSignal,
    output,
    viewChild,
} from '@angular/core';
import { form, FormField, maxLength, required, validate } from '@angular/forms/signals';
import type { Allergen, AllergenRequest } from './api/allergen-models';

@Component({
    selector: 'app-allergen-editor',
    imports: [FormField],
    styleUrl: '../shared/styles/management-editor.css',
    template: `
        <section class="editor" aria-labelledby="allergen-editor-title" [attr.aria-busy]="busy()">
            <header>
                <h2 id="allergen-editor-title" tabindex="-1" #heading>
                    {{ initial() ? 'Allergen bearbeiten' : 'Neues Allergen' }}
                </h2>
            </header>

            @if (serverError()) {
                <p class="error feedback" role="alert">{{ serverError() }}</p>
            }

            <form (submit)="submit($event)" novalidate>
                <fieldset [disabled]="busy()">
                    <div class="field">
                        <label for="allergen-name">Name</label>
                        <input
                            id="allergen-name"
                            type="text"
                            [formField]="fields.name"
                            autocomplete="off"
                            [attr.aria-describedby]="showNameError() ? 'allergen-name-error' : null"
                        />
                        @if (showNameError()) {
                            <p id="allergen-name-error" class="error" role="alert">
                                Bitte gib einen Namen mit 1 bis 100 Zeichen ein.
                            </p>
                        }
                    </div>
                </fieldset>
                <div class="form-actions">
                    <button class="primary" type="submit" [disabled]="busy()">
                        Allergen speichern
                    </button>
                    <button type="button" (click)="cancelled.emit()" [disabled]="busy()">
                        Abbrechen
                    </button>
                </div>
            </form>
        </section>
    `,
})
export class AllergenEditor {
    readonly initial = input<Allergen | null>(null);
    readonly busy = input(false);
    readonly serverError = input('');
    readonly saved = output<AllergenRequest>();
    readonly cancelled = output<void>();

    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
    private readonly attempted = linkedSignal({ source: this.initial, computation: () => false });
    private readonly values = linkedSignal(() => ({ name: this.initial()?.name ?? '' }));

    readonly fields = form(this.values, (path) => {
        required(path.name);
        maxLength(path.name, 100);
        validate(path.name, ({ value }) => (value().trim() ? null : { kind: 'blank' }));
    });

    constructor() {
        afterRenderEffect(() => {
            this.initial();
            this.heading().nativeElement.focus();
        });
    }

    showNameError(): boolean {
        const name = this.fields.name();
        return name.invalid() && (name.touched() || this.attempted());
    }

    submit(event: Event) {
        event.preventDefault();
        this.attempted.set(true);

        if (this.busy() || this.fields().invalid()) return;

        this.saved.emit({ name: this.values().name.trim() });
    }
}
