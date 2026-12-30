import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { DiningTable, Room } from './floor-api';
import { TableEditor } from './table-editor';

const hall: Room = { id: 'room-1', name: 'Saal', description: null, active: true, activeTables: 1, version: 0 };
const t1: DiningTable = { id: 'table-1', roomId: 'room-1', roomName: 'Saal', label: 'T1', capacity: 4, active: true, version: 0 };

// The editor only validates and emits; HTTP calls belong to the page.
describe('TableEditor', () => {
    let fixture: ComponentFixture<TableEditor>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [TableEditor] });
        fixture = TestBed.createComponent(TableEditor);
        fixture.componentRef.setInput('rooms', [hall]);
        root = fixture.nativeElement;
    });

    function setValue(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
    }

    function saveButton() {
        return [...root.querySelectorAll('button')].find(
            (button) => button.textContent?.trim() === 'Tisch speichern',
        )!;
    }

    it('needs a room, a label and 1 to 20 whole seats', () => {
        fixture.detectChanges();
        setValue('#table-label', 'T2');
        expect(saveButton().disabled).toBe(true);

        setValue('#table-room', 'room-1');
        expect(saveButton().disabled).toBe(false);

        for (const invalid of ['0', '21', '2.5']) {
            setValue('#table-capacity', invalid);
            expect(saveButton().disabled).toBe(true);
            expect(root.textContent).toContain('Ein Tisch hat 1 bis 20 Plätze.');
        }
        setValue('#table-capacity', '20');
        expect(saveButton().disabled).toBe(false);
    });

    it('starts with the room of the current filter', () => {
        fixture.componentRef.setInput('preselectedRoomId', 'room-1');
        fixture.detectChanges();
        const saved = vi.fn();
        fixture.componentInstance.saved.subscribe(saved);

        setValue('#table-label', ' Fenster 2 ');
        root.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));

        expect(saved).toHaveBeenCalledWith({
            roomId: 'room-1',
            fields: { label: 'Fenster 2', capacity: 4, active: true },
        });
    });

    it('edits a table in its own room without a room choice', () => {
        fixture.componentRef.setInput('initial', t1);
        fixture.detectChanges();
        const saved = vi.fn();
        fixture.componentInstance.saved.subscribe(saved);

        expect(root.querySelector('#table-room')).toBeNull();
        expect(root.textContent).toContain('Raum: Saal');
        setValue('#table-capacity', '6');
        root.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));

        expect(saved).toHaveBeenCalledWith({
            roomId: 'room-1',
            fields: { label: 'T1', capacity: 6, active: true },
        });
    });
});
