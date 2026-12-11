import { AsyncPipe } from '@angular/common';
import { Component, computed, ElementRef, inject, input, signal, viewChild } from '@angular/core';
import { catchError, map, of, startWith, type Observable } from 'rxjs';
import type { LifecycleStatus } from '../shared/lifecycle-status';
import { CategoryApi, categoryErrorMessage } from './api/category-api';

type UsageKind = 'menus' | 'products';

interface UsageEntry {
    id: string;
    name: string;
    lifecycleStatus: LifecycleStatus;
}

interface UsageVariant {
    title: string;
    loadingMessage: string;
    emptyMessage: string;
    errorMessage: string;
    load: (categoryId: string) => Observable<readonly UsageEntry[]>;
}

type UsageState =
    | { kind: 'loading' }
    | { kind: 'ready'; entries: readonly UsageEntry[] }
    | { kind: 'error'; message: string };

@Component({
    selector: 'app-category-usage',
    imports: [AsyncPipe],
    styleUrl: './category-usage.css',
    template: `
        <details class="category-usage" #details (toggle)="setExpanded(details.open)">
            <summary #summary>{{ variant().title }}</summary>
            @if (usageState() | async; as state) {
                @switch (state.kind) {
                    @case ('loading') {
                        <p role="status">{{ variant().loadingMessage }}</p>
                    }
                    @case ('ready') {
                        @if (state.entries.length) {
                            <ul>
                                @for (entry of state.entries; track entry.id) {
                                    <li>
                                        {{ entry.name }}
                                        @if (entry.lifecycleStatus === 'ARCHIVED') {
                                            <span class="muted">(archiviert)</span>
                                        }
                                    </li>
                                }
                            </ul>
                        } @else {
                            <p class="muted">{{ variant().emptyMessage }}</p>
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
})

export class CategoryUsage {
    private readonly api = inject(CategoryApi);
    private readonly details = viewChild.required<ElementRef<HTMLDetailsElement>>('details');
    readonly categoryId = input.required<string>();
    readonly kind = input.required<UsageKind>();

    private readonly variants: Record<UsageKind, UsageVariant> = {
        menus: {
            title: 'Verwendet in',
            loadingMessage: 'Menüs werden geladen …',
            emptyMessage: 'In keinem Menü verwendet.',
            errorMessage: 'Die verwendenden Menüs konnten nicht geladen werden.',
            load: (id) => this.api.getMenus(id),
        },
        products: {
            title: 'Zugeordnete Produkte',
            loadingMessage: 'Produkte werden geladen …',
            emptyMessage: 'Keine Produkte zugeordnet.',
            errorMessage: 'Die Produkte konnten nicht geladen werden.',
            load: (id) =>
                this.api
                    .getProducts(id)
                    .pipe(
                        map((products) =>
                            [...products].sort((a, b) => a.name.localeCompare(b.name, 'de')),
                        ),
                    ),
        },
    };
    protected readonly variant = computed(() => this.variants[this.kind()]);
    protected readonly usageState = signal<Observable<UsageState> | null>(null);

    reloadIfOpen() {
        if (this.details().nativeElement.open) this.setExpanded(true);
    }

    protected setExpanded(expanded: boolean) {
        if (!expanded) {
            // AsyncPipe unsubscribes from the request when the section closes.
            this.usageState.set(null);
            return;
        }

        const variant = this.variant();
        // Feed observable into signal, so UI can wait for it
        this.usageState.set(
            variant.load(this.categoryId()).pipe(
                map((entries): UsageState => ({ kind: 'ready', entries })),
                startWith<UsageState>({ kind: 'loading' }),
                catchError((error: unknown) =>
                    of<UsageState>({
                        kind: 'error',
                        message: categoryErrorMessage(error, variant.errorMessage),
                    }),
                ),
            ),
        );
    }
}
