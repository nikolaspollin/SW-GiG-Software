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
    invitation: null,
    version: 0,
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

    it('creates a person with the chosen roles and announces the invitation', () => {
        fixture.detectChanges();
        const saved = vi.fn();
        fixture.componentInstance.saved.subscribe(saved);
        expect(root.textContent).toContain('Einladung per E-Mail');
        expect(root.querySelector('input[type="password"]')).toBeNull();

        setValue('#staff-name', '  Ben Küche ');
        setValue('#staff-email', 'ben@gig.local');
        toggle('Küche');
        toggle('Service');
        toggle('E-Mail bei ausverkauften Produkten erhalten');
        submit();

        expect(saved).toHaveBeenCalledWith({
            name: 'Ben Küche',
            email: 'ben@gig.local',
            active: true,
            procurementContact: true,
            roles: ['SERVICE', 'KITCHEN'],
        });
    });

    it('keeps saving disabled without role or valid email', () => {
        fixture.detectChanges();
        setValue('#staff-name', 'Ben');
        setValue('#staff-email', 'no-email');
        expect(saveButton().disabled).toBe(true);
        expect(root.textContent).toContain('Wähle mindestens eine Rolle.');

        setValue('#staff-email', 'ben@gig.local');
        expect(saveButton().disabled).toBe(true);
        toggle('Service');
        expect(saveButton().disabled).toBe(false);
    });

    it('edits an existing person without mentioning an invitation', () => {
        fixture.componentRef.setInput('initial', member);
        fixture.detectChanges();
        const saved = vi.fn();
        fixture.componentInstance.saved.subscribe(saved);

        expect(root.querySelector('h2')?.textContent?.trim()).toBe('Person bearbeiten');
        expect(root.textContent).not.toContain('Einladung');

        toggle('Schänke');
        toggle('Konto aktiv');
        toggle('E-Mail bei ausverkauften Produkten erhalten');
        submit();

        expect(saved).toHaveBeenCalledWith({
            name: 'Anna Service',
            email: 'anna@gig.local',
            active: false,
            procurementContact: false,
            roles: ['SERVICE'],
        });
    });
});
