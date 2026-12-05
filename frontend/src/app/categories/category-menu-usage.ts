import { AsyncPipe } from '@angular/common';
import { Component, inject, input, signal } from '@angular/core';
import { catchError, map, of, startWith, type Observable } from 'rxjs';
import type { MenuResponse } from '../menus/api/menu-models';
import { CategoryApi, categoryErrorMessage } from './api/category-api';

type UsageState =
    | { kind: 'loading' }
    | { kind: 'ready'; menus: MenuResponse[] }
    | { kind: 'error'; message: string };

@Component({
    selector: 'app-category-menu-usage',
    imports: [AsyncPipe],
    template: `
        <details #usage (toggle)="setExpanded(usage.open)">
            <summary #summary>Verwendet in</summary>
            @if (usageState() | async; as state) {
                @switch (state.kind) {
                    @case ('loading') {
                        <p role="status">Menüs werden geladen …</p>
                    }
                    @case ('ready') {
                        @if (state.menus.length) {
                            <ul>
                                @for (menu of state.menus; track menu.id) {
                                    <li>
                                        {{ menu.name }}
                                        @if (menu.lifecycleStatus === 'ARCHIVED') {
                                            <span class="muted">(archiviert)</span>
                                        }
                                    </li>
                                }
                            </ul>
                        } @else {
                            <p class="muted">In keinem Menü verwendet.</p>
                        }
                    }
                    @case ('error') {
                        <p class="error" role="alert">{{ state.message }}</p>
                        <button type="button" (click)="setExpanded(true); summary.focus()">
                            Erneut versuchen
                        </button>
                    }
                }
            }
        </details>
    `,
    styles: `
        :host {
            display: block;
            margin-block: 0.75rem;
        }
        summary {
            width: fit-content;
            padding-block: 0.2rem;
            color: #173b31;
            cursor: pointer;
            font-weight: 600;
        }
        p {
            margin: 0.25rem 0;
        }
        ul {
            margin: 0.25rem 0 0;
            padding-inline-start: 1.35rem;
            overflow-wrap: anywhere;
        }
    `,
})

export class CategoryMenuUsage {
    private readonly api = inject(CategoryApi);
    readonly categoryId = input.required<string>();
    protected readonly usageState = signal<Observable<UsageState> | null>(null);

    protected setExpanded(expanded: boolean) {
        if (!expanded) {
            this.usageState.set(null);
            return;
        }

        // Fetch all menus of the current category and feed them into an async pipeline (error handling + initial value)
        this.usageState.set(
            this.api.getMenus(this.categoryId()).pipe(
                map((menus): UsageState => ({ kind: 'ready', menus })),
                startWith<UsageState>({ kind: 'loading' }),
                catchError((error: unknown) =>
                    of<UsageState>({
                        kind: 'error',
                        message: categoryErrorMessage(
                            error,
                            'Die verwendenden Menüs konnten nicht geladen werden.',
                        ),
                    }),
                ),
            ),
        );
    }
}
