export interface Extra {
    id: string;
    name: string;
    surcharge: number;
    maximumQuantity: number;
}

/** A null ID tells the API to create a new extra. */
export type ExtraRequest = Omit<Extra, 'id'> & { id: string | null };

/** Empty numeric inputs are null while editing. Both numbers are required on submission. */
export interface ExtraFormValues extends Omit<ExtraRequest, 'surcharge' | 'maximumQuantity'> {
    surcharge: number | null;
    maximumQuantity: number | null;
}
