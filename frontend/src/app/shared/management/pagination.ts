import { Component, input, output } from '@angular/core';

export interface Page<T> {
    content: T[];
    page: { number: number; size: number; totalElements: number; totalPages: number };
}

@Component({
    selector: 'app-pagination',
    template: `
        @let current = page();
        @if (current.totalPages > 1 || current.number > 0) {
            <nav class="actions" [attr.aria-label]="label()">
                <button
                    type="button"
                    [disabled]="disabled() || current.number === 0"
                    (click)="move.emit(current.number - 1)"
                >
                    Zurück
                </button>
                @if (current.number < current.totalPages) {
                    Seite {{ current.number + 1 }} von {{ current.totalPages }}
                }
                <button
                    type="button"
                    [disabled]="disabled() || current.number + 1 >= current.totalPages"
                    (click)="move.emit(current.number + 1)"
                >
                    Weiter
                </button>
            </nav>
        }
    `,
    styleUrl: '../styles/management-actions.css',
    styles: 'nav { align-items: center; }',
})
export class Pagination {
    readonly page = input.required<Page<unknown>['page']>();
    readonly label = input.required<string>();
    readonly disabled = input(false);
    readonly move = output<number>();
}
