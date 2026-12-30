import { max, maxLength, min, required, schema, validate } from '@angular/forms/signals';
import type { ExtraFormValues, ExtraRequest } from './extra-models';

// Encapsulates validation logic for each extra in the parent form
export const extraSchema = schema<ExtraFormValues>((path) => {
    required(path.name);
    maxLength(path.name, 100);
    validate(path.name, ({ value }) => (value().trim() ? null : { kind: 'blank' }));

    required(path.surcharge);
    min(path.surcharge, 0);
    max(path.surcharge, 9_999_999_999.99);
    validate(path.surcharge, ({ value }) =>
        value() === null || /^\d+(?:\.\d{1,2})?$/.test(String(value()))
            ? null
            : { kind: 'surcharge' },
    );

    required(path.maximumQuantity);
    min(path.maximumQuantity, 1);
    max(path.maximumQuantity, 10);
    validate(path.maximumQuantity, ({ value }) =>
        value() === null || Number.isInteger(value()) ? null : { kind: 'quantity' },
    );
});

/** Converts validated form values to API requests, trimming names and preserving IDs. */
export function toExtraRequests(extras: readonly ExtraFormValues[]): ExtraRequest[] {
    // Both numeric fields are required by the parent form before it submits the request.
    return extras.map(({ id, name, surcharge, maximumQuantity }) => ({
        id,
        name: name.trim(),
        surcharge: surcharge!,
        maximumQuantity: maximumQuantity!,
    }));
}
