import { toAmountText } from './components/digits.ts'
import { checkPrice } from './product-rules.ts'
import { todayInShop } from './shop-date.ts'
import { toAmount, toThousandths } from './thousandths.ts'

/**
 * The same rules and messages as PaymentRules.java, so a mistake shows before sending. The server
 * decides, and it alone knows the invoices that the amount reaches (BR-16). Each check returns the
 * message of the problem, or undefined.
 */

/** @param remaining what the customer owes, as the server sent it */
export function checkPaymentAmount(typed: string, remaining: string) {
  if (checkPrice(typed)) return 'أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى'
  if (exceedsRemaining(typed, remaining))
    return `المبلغ أكبر من المتبقي على الزبون، وهو ${remaining} د.أ`
}

/** BR-04. False while the text is not an amount. */
export const exceedsRemaining = (typed: string, remaining: string) =>
  !checkPrice(typed) && toThousandths(toAmountText(typed)) > toThousandths(remaining)

/** All that remains, while the amount is wrong. */
export function balanceAfter(typed: string, remaining: string): string {
  if (checkPaymentAmount(typed, remaining)) return remaining
  return toAmount(toThousandths(remaining) - toThousandths(toAmountText(typed)))
}

/** Both are YYYY-MM-DD, so the order of the text is the order of the days. */
export function checkPaymentDate(date: string, today = todayInShop()) {
  if (date === '') return 'اختر تاريخ الدفعة'
  if (date > today) return 'تاريخ الدفعة لا يمكن أن يكون في المستقبل'
}
