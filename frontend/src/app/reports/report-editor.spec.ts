import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { ReportSummary } from './report-api';
import { ReportEditor } from './report-editor';

const existing: ReportSummary = {
    id: 'report-1',
    version: 2,
    name: 'Abendvergleich',
    fromDate: '2026-12-01',
    untilDate: '2026-12-07',
    filters: [
        { field: 'TABLE', value: 'Tisch 1' },
        { field: 'SOURCE', value: 'QR' },
    ],
    ownerName: 'Demo Manager',
    createdAt: '2026-12-25T10:00:00Z',
    updatedAt: '2026-12-25T10:00:00Z',
};

// The editor only validates and emits; HTTP calls belong to the page.
describe('ReportEditor', () => {
    let fixture: ComponentFixture<ReportEditor>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [ReportEditor] });
        fixture = TestBed.createComponent(ReportEditor);
        root = fixture.nativeElement;
    });

    function setValue(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
    }

    function submit() {
        root.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    }

    function saveButton() {
        return [...root.querySelectorAll('button')].find(
            (button) => button.textContent?.trim() === 'Auswertung speichern',
        )!;
    }

    it('creates a report with the entered criteria', () => {
        fixture.detectChanges();
        const created = vi.fn();
        fixture.componentInstance.created.subscribe(created);

        setValue('#report-name', ' Q4 ');
        setValue('#report-from', '2026-10-01');
        setValue('#report-until', '2026-10-07');
        setValue('#report-table', ' Tisch 2 ');
        setValue('#report-source', 'SERVICE');
        submit();

        expect(created).toHaveBeenCalledWith({
            name: 'Q4',
            fromDate: '2026-10-01',
            untilDate: '2026-10-07',
            tableName: 'Tisch 2',
            source: 'SERVICE',
        });
    });

    it('keeps saving disabled while name or date range is invalid', () => {
        fixture.detectChanges();
        setValue('#report-name', '   ');
        setValue('#report-from', '2026-10-07');
        setValue('#report-until', '2026-10-01');
        root.querySelector('#report-until')!.dispatchEvent(new Event('blur'));
        fixture.detectChanges();

        expect(saveButton().disabled).toBe(true);
        expect(root.textContent).toContain('Das Enddatum darf nicht vor dem Startdatum liegen.');
    });

    it('edits an existing report with its filters', () => {
        fixture.componentRef.setInput('initial', existing);
        fixture.detectChanges();
        const updated = vi.fn();
        fixture.componentInstance.updated.subscribe(updated);

        expect(root.querySelector('h2')?.textContent?.trim()).toBe('Auswertung bearbeiten');
        expect(root.querySelector<HTMLInputElement>('#report-name')!.value).toBe('Abendvergleich');
        expect(root.querySelector<HTMLInputElement>('#report-table')!.value).toBe('Tisch 1');
        expect(root.querySelector<HTMLSelectElement>('#report-source')!.value).toBe('QR');

        setValue('#report-name', 'Abendvergleich neu');
        submit();

        expect(updated).toHaveBeenCalledWith({
            name: 'Abendvergleich neu',
            fromDate: '2026-12-01',
            untilDate: '2026-12-07',
            tableName: 'Tisch 1',
            source: 'QR',
        });
    });
});
