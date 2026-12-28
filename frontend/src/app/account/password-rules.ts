import type { FieldValidator } from '@angular/forms/signals';

export const MIN_PASSWORD_LENGTH = 8;
// BCrypt hashes at most 72 bytes; umlauts take two of them.
const MAX_PASSWORD_BYTES = 72;

/** Explains why a new password is not acceptable, or returns null; the backend checks the same rules. */
export function passwordProblem(password: string): string | null {
    if (password.length < MIN_PASSWORD_LENGTH || !password.trim())
        return `Das Passwort muss mindestens ${MIN_PASSWORD_LENGTH} Zeichen lang sein.`;
    if (new TextEncoder().encode(password).length > MAX_PASSWORD_BYTES)
        return 'Das Passwort ist zu lang.';
    return null;
}

/** Form rule for a new password. */
export const newPassword: FieldValidator<string> = ({ value }) => {
    const message = passwordProblem(value());
    return message ? { kind: 'password', message } : null;
};
