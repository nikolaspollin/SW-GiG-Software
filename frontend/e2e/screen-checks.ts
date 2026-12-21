import AxeBuilder from '@axe-core/playwright';
import { expect, type Page } from '@playwright/test';

const SIZES = [
    { width: 1280, height: 900 },
    { width: 1024, height: 768 },
    { width: 768, height: 1024 },
    { width: 390, height: 844 },
    { width: 360, height: 740 },
    { width: 320, height: 568 },
];

export async function expectNoAccessibilityViolations(page: Page) {
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
}

/** Checks every width for horizontal scrolling and for controls that are too small to tap. */
export async function expectToFitAllScreens(page: Page) {
    for (const size of SIZES) {
        await page.setViewportSize(size);
        const problems = await page.evaluate(() => {
            const found: string[] = [];
            if (document.documentElement.scrollWidth > window.innerWidth) {
                found.push(`page is ${document.documentElement.scrollWidth}px wide`);
            }
            const controls = 'main button, main select, main input:not([type="checkbox"]), main textarea, main .check';
            for (const control of document.querySelectorAll(controls)) {
                const box = control.getBoundingClientRect();
                if (box.height === 0) continue;
                const name = control.getAttribute('aria-label') ?? (control.id || control.textContent?.trim());
                if (Math.round(box.height) < 44) found.push(`${name} is ${box.height}px high`);
                if (box.left < 0 || box.right > window.innerWidth) found.push(`${name} is cut off`);
            }
            return found;
        });
        expect(problems, `at ${size.width}px`).toEqual([]);
    }
    await page.setViewportSize(SIZES[0]);
}
