import type { Extra } from '../extras/extra-models';

export interface ItemEditorTexts {
    title: (product: string, editing: boolean) => string;
    price: (price: number) => string;
    legend: string;
    quantity: string;
    extra: (extra: Extra) => string;
    note: string;
    invalid: string;
    save: string;
    cancel: string;
}

const english = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'EUR' });
const german = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' });

export const ENGLISH_EDITOR_TEXTS: ItemEditorTexts = {
    title: (product, editing) => `${editing ? 'Edit' : 'Add'} ${product}`,
    price: (price) =>
        `Base price: ${english.format(price)}. Extra quantities apply to each serving.`,
    legend: 'Item details',
    quantity: 'Servings (1–99)',
    extra: ({ name, surcharge, maximumQuantity }) =>
        `${name} (+${english.format(surcharge)} each, max. ${maximumQuantity})`,
    note: 'Note (optional, up to 500 characters)',
    invalid: 'Enter valid quantities and a note of at most 500 characters.',
    save: 'Save item',
    cancel: 'Cancel',
};

export const GERMAN_EDITOR_TEXTS: ItemEditorTexts = {
    title: (product, editing) => `${product} ${editing ? 'bearbeiten' : 'hinzufügen'}`,
    price: (price) => `Grundpreis: ${german.format(price)}. Extras gelten pro Portion.`,
    legend: 'Angaben zur Position',
    quantity: 'Portionen (1–99)',
    extra: ({ name, surcharge, maximumQuantity }) =>
        `${name} (+${german.format(surcharge)} pro Stück, max. ${maximumQuantity})`,
    note: 'Notiz (optional, bis 500 Zeichen)',
    invalid: 'Gib gültige Mengen und eine Notiz mit höchstens 500 Zeichen ein.',
    save: 'Position speichern',
    cancel: 'Abbrechen',
};
