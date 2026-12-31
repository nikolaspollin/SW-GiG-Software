import { maxLength, pattern, required, schema } from '@angular/forms/signals';

export const changeReason = schema<string>((reason) => {
    required(reason);
    pattern(reason, /\S/);
    maxLength(reason, 500);
});
