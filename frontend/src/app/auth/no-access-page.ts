import { Component } from '@angular/core';

/** Explains that the signed-in staff member lacks the role for the requested screen. */
@Component({
    selector: 'app-no-access-page',
    template: `
        <main class="no-access" aria-labelledby="no-access-title">
            <h1 id="no-access-title">Keine Berechtigung</h1>
            <p>Dein Konto hat keine Rolle, die diese Seite öffnen darf. Wende dich an die Leitung.</p>
        </main>
    `,
    styles: `
        .no-access {
            max-width: 40rem;
            margin: 3rem auto;
            padding: 0 1rem;
        }
    `,
})
export class NoAccessPage {}
