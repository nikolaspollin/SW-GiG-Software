import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { Mock } from 'vitest';
import type { Room, RoomFields } from './floor-api';
import { RoomEditor } from './room-editor';

const hall: Room = { id: 'room-1', name: 'Saal', description: 'Hauptraum', active: true, activeTables: 1, version: 0 };

// The editor only validates and emits; HTTP calls belong to the page.
describe('RoomEditor', () => {
    let fixture: ComponentFixture<RoomEditor>;
    let root: HTMLElement;
    let saved: Mock<(fields: RoomFields) => void>;

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [RoomEditor] });
        fixture = TestBed.createComponent(RoomEditor);
        root = fixture.nativeElement;
        saved = vi.fn();
        fixture.componentInstance.saved.subscribe(saved);
    });

    function setValue(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector)!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('blur'));
        fixture.detectChanges();
    }

    function button(label: string) {
        return [...root.querySelectorAll('button')].find((item) => item.textContent?.trim() === label)!;
    }

    function submit() {
        root.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    }

    it('needs a name with at most 80 characters', () => {
        fixture.detectChanges();
        expect(button('Raum speichern').disabled).toBe(true);

        for (const invalid of ['', '   ', 'n'.repeat(81)]) {
            setValue('#room-name', invalid);
            expect(button('Raum speichern').disabled).toBe(true);
            expect(root.textContent).toContain('Gib einen Namen mit höchstens 80 Zeichen ein.');
        }
        submit();
        expect(saved).not.toHaveBeenCalled();

        setValue('#room-name', 'n'.repeat(80));
        expect(button('Raum speichern').disabled).toBe(false);
        expect(root.querySelector('.error')).toBeNull();
    });

    it('limits the description to 255 characters', () => {
        fixture.detectChanges();
        setValue('#room-name', 'Terrasse');

        setValue('#room-description', 'd'.repeat(256));
        expect(button('Raum speichern').disabled).toBe(true);
        expect(root.textContent).toContain('Die Beschreibung darf höchstens 255 Zeichen lang sein.');

        setValue('#room-description', 'd'.repeat(255));
        expect(button('Raum speichern').disabled).toBe(false);
    });

    it('creates an active room and trims the text', () => {
        fixture.detectChanges();
        expect(root.querySelector('h2')?.textContent?.trim()).toBe('Raum anlegen');

        setValue('#room-name', ' Terrasse ');
        setValue('#room-description', '  ');
        submit();

        expect(saved).toHaveBeenCalledExactlyOnceWith({ name: 'Terrasse', description: null, active: true });
    });

    it('starts with the values of the edited room and can retire it', () => {
        fixture.componentRef.setInput('initial', hall);
        fixture.detectChanges();
        expect(root.querySelector('h2')?.textContent?.trim()).toBe('Raum bearbeiten');
        expect(root.querySelector<HTMLInputElement>('#room-name')!.value).toBe('Saal');
        expect(root.querySelector<HTMLTextAreaElement>('#room-description')!.value).toBe('Hauptraum');

        setValue('#room-name', 'Großer Saal');
        root.querySelector<HTMLInputElement>('input[type="checkbox"]')!.click();
        submit();

        expect(saved).toHaveBeenCalledExactlyOnceWith({
            name: 'Großer Saal',
            description: 'Hauptraum',
            active: false,
        });
    });

    it('does not save twice while busy and keeps the input when the server refuses it', () => {
        fixture.detectChanges();
        setValue('#room-name', 'Saal');
        fixture.componentRef.setInput('busy', true);
        fixture.detectChanges();
        submit();
        expect(saved).not.toHaveBeenCalled();
        expect(root.querySelector('fieldset')!.disabled).toBe(true);

        fixture.componentRef.setInput('busy', false);
        fixture.componentRef.setInput('serverError', 'Es gibt schon einen Raum mit diesem Namen.');
        fixture.detectChanges();
        expect(root.querySelector('[role="alert"]')?.textContent).toContain('schon einen Raum');
        expect(root.querySelector<HTMLInputElement>('#room-name')!.value).toBe('Saal');
    });

    it('closes without saving', () => {
        fixture.detectChanges();
        const cancelled = vi.fn();
        fixture.componentInstance.cancelled.subscribe(cancelled);

        button('Schließen').click();

        expect(cancelled).toHaveBeenCalledOnce();
        expect(saved).not.toHaveBeenCalled();
    });
});
