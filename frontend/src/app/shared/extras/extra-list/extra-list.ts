import { Component, input } from '@angular/core';
import type { Extra } from '../extra-models';

const euro = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' });

@Component({
    selector: 'app-extra-list',
    templateUrl: './extra-list.html',
    styleUrl: './extra-list.css',
    host: {
        '[hidden]': 'extras().length === 0',
    },
})
export class ExtraList {
    readonly label = input.required<string>();
    readonly extras = input.required<readonly Extra[]>();

    protected readonly formatPrice = euro.format;
}
