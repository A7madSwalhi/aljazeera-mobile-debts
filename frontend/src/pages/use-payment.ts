import { useAnswer } from '../api/use-answer.ts'
import type { PaymentPreview } from '../payment-rules.ts'
import type { PaymentMethod } from '../payment-methods.ts'

type Reference = { id: number; receiptNo: number }

/** The answer of GET /api/payments/{id}, and of every change of a payment. */
export type Payment = {
  id: number
  receiptNo: number
  customerName: string
  /** All of it, also when it paid several invoices. */
  amount: string
  method: PaymentMethod
  paidAt: string
  /** What the customer owes now. Null for a user who may not see it, and never for an editor. */
  customerBalance: string | null
  allocations: NonNullable<PaymentPreview['allocations']>
  voided: { reason: string; replacement: Reference | null } | null
  /** The voided payment that this one corrects. */
  replaces: Reference | null
}

/** In the words of the server. */
export const ALREADY_VOIDED = 'هذه الدفعة ملغاة سابقًا.'

export function usePayment(id: number) {
  const { answer: payment, ...rest } = useAnswer<Payment>(`/api/payments/${id}`)
  return { payment, ...rest }
}
