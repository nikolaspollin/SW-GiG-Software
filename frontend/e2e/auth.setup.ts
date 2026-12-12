import { expect, test as setup } from '@playwright/test';

// The stored session is reused by the management tests (see storageState in playwright.config.ts).
const MANAGER_STATE = 'test-results/.auth/manager.json';

// The server only checks that the CSRF cookie and header match. A fixed cookie value lets direct
// API calls in tests send the same value via extraHTTPHeaders in playwright.config.ts.
const E2E_CSRF_TOKEN = 'e2e-csrf-token';

setup('sign in as demo manager', async ({ page, baseURL }) => {
    await page.goto('/login');
    await page.getByLabel('E-Mail-Adresse', { exact: true }).fill('manager@gig.local');
    await page.getByLabel('Passwort', { exact: true }).fill('gig-demo');
    await page.getByRole('button', { name: 'Anmelden', exact: true }).click();

    await expect(page.getByRole('button', { name: 'Abmelden', exact: true })).toBeVisible();
    await page.context().addCookies([
        { name: 'XSRF-TOKEN', value: E2E_CSRF_TOKEN, domain: new URL(baseURL!).hostname, path: '/' },
    ]);
    await page.context().storageState({ path: MANAGER_STATE });
});
