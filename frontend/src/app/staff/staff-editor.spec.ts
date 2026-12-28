import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { StaffMember } from './staff-api';
import { StaffEditor } from './staff-editor';

const member: StaffMember = {
    id: 'staff-1',
    name: 'Anna Service',
    email: 'anna@gig.local',
    active: true,
    procurementContact: true,
    roles: ['SERVICE', 'BAR'],
};

// The editor only validates and emits; HTTP calls belong to the page.
describe('StaffEditor', () => {
    let fixture: ComponentFixture<StaffEditor>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [StaffEditor] });
        fixture = TestBed.createComponent(StaffEditor);
        root = fixture.nativeElement;
    });

    function setValue(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement>(selector)!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();
    }

    function toggle(label: string) {
        const box = [...root.querySelectorAll<HTMLLabelElement>('label.check')]
            .find((item) => item.textContent?.trim() === label)!
            .querySelector('input')!;
        box.click();
        fixture.detectChanges();
    }

    function submit() {
        root.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    }

    function saveButton() {
        return [...root.querySelectorAll('button')].find(
            (button) => button.textContent?.trim() === 'Person speichern',
        )!;
    }

    it('creates a person with initial password and the chosen roles', () => {
        fixture.detectChanges();
        const created = vi.fn();
        fixture.componentInstance.created.subscribe(created);

        setValue('#staff-name', '  Ben Küche ');
        setValue('#staff-email', 'ben@gig.local');
        setValue('#staff-password', 'secret-pass');
        toggle('Küche');
        toggle('Service');
        toggle('E-Mail bei ausverkauften Produkten erhalten');
        submit();

        expect(created).toHaveBeenCalledWith({
            name: 'Ben Küche',
            email: 'ben@gig.local',
            active: true,
            procurementContact: true,
            roles: ['SERVICE', 'KITCHEN'],
            initialPassword: 'secret-pass',
        });
    });

    it('keeps saving disabled without role, valid email or long enough password', () => {
        fixture.detectChanges();
        setValue('#staff-name', 'Ben');
        setValue('#staff-email', 'no-email');
        setValue('#staff-password', 'short');
        expect(saveButton().disabled).toBe(true);
        expect(root.textContent).toContain('Wähle mindestens eine Rolle.');

        setValue('#staff-email', 'ben@gig.local');
        toggle('Service');
        expect(saveButton().disabled).toBe(true);

        setValue('#staff-password', 'long-enough');
        expect(saveButton().disabled).toBe(false);
    });

    it('rejects a password with more than 72 bytes even if it has fewer characters', () => {
        fixture.detectChanges();
        setValue('#staff-name', 'Ben');
        setValue('#staff-email', 'ben@gig.local');
        toggle('Service');

        // 40 characters, but 80 bytes: each umlaut takes two bytes.
        setValue('#staff-password', 'ä'.repeat(40));
        root.querySelector('#staff-password')!.dispatchEvent(new Event('blur'));
        fixture.detectChanges();
        expect(saveButton().disabled).toBe(true);
        expect(root.textContent).toContain('Das Passwort ist zu lang.');

        setValue('#staff-password', 'a'.repeat(72));
        expect(saveButton().disabled).toBe(false);
    });

    it('edits an existing person without a password field', () => {
        fixture.componentRef.setInput('initial', member);
        fixture.detectChanges();
        const updated = vi.fn();
        fixture.componentInstance.updated.subscribe(updated);

        expect(root.querySelector('h2')?.textContent?.trim()).toBe('Person bearbeiten');
        expect(root.querySelector('#staff-password')).toBeNull();

        toggle('Schänke');
        toggle('Konto aktiv');
        toggle('E-Mail bei ausverkauften Produkten erhalten');
        submit();

        expect(updated).toHaveBeenCalledWith({
            name: 'Anna Service',
            email: 'anna@gig.local',
            active: false,
            procurementContact: false,
            roles: ['SERVICE'],
        });
    });
});
