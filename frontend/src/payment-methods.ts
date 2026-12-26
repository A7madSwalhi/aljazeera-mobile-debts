/** Named as in the API. */
export type PaymentMethod = 'CASH' | 'CLIQ' | 'OTHER'

export const methodNames: Record<PaymentMethod, string> = {
  CASH: 'نقدًا',
  CLIQ: 'كليك',
  OTHER: 'أخرى',
}
