import {
    afterNextRender,
    Component,
    DestroyRef,
    ElementRef,
    inject,
    Injector,
    OnInit,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';
import { GuestMenuApi } from './api/guest-menu-api';
import type { GuestMenuResponse } from './api/guest-menu-models';

const euro = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' });

@Component({
    selector: 'app-guest-menu-page',
    templateUrl: './guest-menu-page.html',
    styleUrls: ['../shared/styles/management-page.css', './guest-menu-page.css'],
})
export class GuestMenuPage implements OnInit {
    private readonly api = inject(GuestMenuApi);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

    protected readonly response = signal<GuestMenuResponse | null>(null);
    protected readonly loading = signal(false);
    protected readonly error = signal('');
    protected readonly formatPrice = euro.format;

    ngOnInit() {
        void this.loadPage();
    }

    protected async loadPage(page = this.response()?.page.number ?? 0) {
        if (this.loading()) return;

        const previous = this.response();
        this.loading.set(true);
        this.error.set('');

        try {
            const response = await firstValueFrom(
                this.api
                    .getPage(page, previous?.menu?.id)
                    .pipe(takeUntilDestroyed(this.destroyRef)),
            );
            if (this.destroyRef.destroyed) return;

            // Apply the menu and page together. The server may have switched to a new menu.
            this.response.set(response);
        } catch {
            if (this.destroyRef.destroyed) return;

            this.error.set(
                'Die Speisekarte konnte nicht geladen werden. Bitte versuche es erneut.',
            );
        } finally {
            if (!this.destroyRef.destroyed) {
                this.loading.set(false);

                // Pagination can replace the content above the buttons or remove the buttons.
                if (previous) {
                    afterNextRender(() => this.heading().nativeElement.focus(), {
                        injector: this.injector,
                    });
                }
            }
        }
    }
}
