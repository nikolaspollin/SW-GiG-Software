import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ReportSendDialog } from './report-send-dialog';

describe('ReportSendDialog', () => {
    let fixture: ComponentFixture<ReportSendDialog>;
    let dialog: HTMLDialogElement;

    beforeEach(() => {
        fixture = TestBed.createComponent(ReportSendDialog);
        fixture.componentRef.setInput('reportName', 'Abendvergleich');
        fixture.detectChanges();
        dialog = fixture.nativeElement.querySelector('dialog');

        // jsdom has no native modal behavior; focus and modality remain covered by browser tests.
        Object.defineProperties(dialog, {
            showModal: { value: () => dialog.setAttribute('open', ''), configurable: true },
            close: { value: () => dialog.removeAttribute('open'), configurable: true },
        });
    });

    async function render() {
        fixture.detectChanges();
        await fixture.whenStable();
    }

    async function open() {
        fixture.componentRef.setInput('open', true);
        await render();
    }

    function recipientInput() {
        return dialog.querySelector<HTMLInputElement>('input[type=email]')!;
    }

    function type(value: string) {
        const input = recipientInput();
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();
    }

    function button(label: string) {
        return [...dialog.querySelectorAll('button')].find(
            (item) => item.textContent?.trim() === label,
        )!;
    }

    it('opens with the report name and a fresh recipient field', async () => {
        expect(dialog.open).toBe(false);
        await open();
        expect(dialog.open).toBe(true);
        expect(dialog.querySelector('h2')?.textContent).toBe('Auswertung per E-Mail senden');
        expect(dialog.textContent).toContain('„Abendvergleich“');
        expect(recipientInput().value).toBe('');

        type('old@example.com');
        fixture.componentRef.setInput('open', false);
        await render();
        expect(dialog.open).toBe(false);
        await open();
        expect(recipientInput().value).toBe('');
    });

    it('emits a valid recipient and blocks invalid addresses', async () => {
        const sent = vi.fn();
        fixture.componentInstance.sent.subscribe(sent);
        await open();

        expect(button('Senden').disabled).toBe(true);
        type('kein-posten');
        recipientInput().dispatchEvent(new Event('blur'));
        fixture.detectChanges();
        expect(button('Senden').disabled).toBe(true);
        expect(dialog.textContent).toContain('Bitte gib eine gültige E-Mail-Adresse ein.');
        dialog.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
        expect(sent).not.toHaveBeenCalled();

        type('manager@example.com');
        dialog.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
        expect(sent).toHaveBeenCalledWith('manager@example.com');
    });

    it('shows the server error, keeps the address for a retry and blocks cancel while busy', async () => {
        const cancelled = vi.fn();
        fixture.componentInstance.cancelled.subscribe(cancelled);
        await open();
        type('manager@example.com');
        fixture.componentRef.setInput('error', 'Die E-Mail konnte nicht gesendet werden.');
        await render();

        expect(dialog.querySelector('[role=alert]')?.textContent).toContain(
            'konnte nicht gesendet werden',
        );
        expect(recipientInput().value).toBe('manager@example.com');

        fixture.componentRef.setInput('busy', true);
        await render();
        expect(button('Abbrechen').disabled).toBe(true);
        expect(button('Senden').disabled).toBe(true);
        expect(dialog.querySelector('[role=status]')?.textContent).toContain('Wird gesendet');
        const escape = new Event('cancel', { cancelable: true });
        dialog.dispatchEvent(escape);
        expect(escape.defaultPrevented).toBe(true);
        expect(cancelled).not.toHaveBeenCalled();
    });

    it('cancels with the button and Escape and closes when destroyed', async () => {
        const cancelled = vi.fn();
        fixture.componentInstance.cancelled.subscribe(cancelled);
        await open();

        button('Abbrechen').click();
        const escape = new Event('cancel', { cancelable: true });
        dialog.dispatchEvent(escape);
        expect(cancelled).toHaveBeenCalledTimes(2);
        expect(escape.defaultPrevented).toBe(true);

        fixture.destroy();
        expect(dialog.open).toBe(false);
    });
});
