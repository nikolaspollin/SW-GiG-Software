import { Component, input } from '@angular/core';
import type { Allergen } from '../../allergens/api/allergen-models';

@Component({
    selector: 'app-allergen-pills',
    template: `
        @if (allergens().length > 0) {
            <ul role="list" [attr.aria-label]="label()">
                @for (allergen of allergens(); track allergen.id) {
                    <li>{{ allergen.name }}</li>
                }
            </ul>
        }
    `,
    styles: `
        :host {
            display: block;
            min-width: 0;
        }
        ul {
            display: flex;
            flex-wrap: wrap;
            gap: 0.3rem;
            list-style: none;
            margin: 0.25rem 0 0;
            padding: 0;
        }
        li {
            padding: 0.1rem 0.55rem;
            border-radius: 0.85rem;
            background: #e1e9e2;
            color: #173b31;
            font-size: 0.85rem;
            overflow-wrap: anywhere;
            min-width: 0;
        }
    `,
})
export class AllergenPills {
    readonly allergens = input<readonly Allergen[]>([]);
    readonly label = input('Allergene');
}
