import { toAmountText } from './components/digits.ts'
import { checkPrice } from './product-rules.ts'
import { todayInShop } from './shop-date.ts'
import { toAmount, toThousandths } from './thousandths.ts'

/**
 * The same rules and messages as PaymentRules.java, so a mistake shows before sending. The server
 * decides, and it alone knows the invoices that the amount reaches (BR-16). Each check returns the
 * message of the problem, or undefined.
 */

/** An invoice or an old debt that is not paid yet, as the server sent it. */
export type OpenInvoice = {
  id: number
  invoiceNo: number
  type: 'SALE' | 'OPENING_BALANCE'
  invoiceDate: string
  remaining: string
}

/**
 * @param remaining on what is paid: all that the customer owes, or the chosen invoices (BR-19)
 */
export function checkPaymentAmount(typed: string, remaining: string, isChosen = false) {
  if (checkPrice(typed)) return 'أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى'
  if (exceedsRemaining(typed, remaining))
    return `المبلغ أكبر من المتبقي على ${isChosen ? 'الفواتير المختارة' : 'الزبون'}، وهو ${remaining} د.أ`
}

/** BR-04. False while the text is not an amount. */
export const exceedsRemaining = (typed: string, remaining: string) =>
  !checkPrice(typed) && toThousandths(toAmountText(typed)) > toThousandths(remaining)

/** What the customer owes without the amount, or all of it while the amount is wrong. */
export function balanceAfter(typed: string, balance: string, payable = balance): string {
  if (checkPaymentAmount(typed, payable)) return balance
  return toAmount(toThousandths(balance) - toThousandths(toAmountText(typed)))
}

export const totalRemaining = (invoices: OpenInvoice[]) =>
  toAmount(invoices.reduce((total, { remaining }) => total + toThousandths(remaining), 0n))

/**
 * What each invoice gets, by its id, as PaymentDistribution.java does it. Without the invoices
 * that get nothing, and empty while the amount is wrong.
 *
 * @param invoices the oldest first, as the server sent them
 */
export function distribute(typed: string, invoices: OpenInvoice[]): Map<number, string> {
  const shares = new Map<number, string>()
  if (checkPaymentAmount(typed, totalRemaining(invoices))) return shares
  let left = toThousandths(toAmountText(typed))
  for (const { id, remaining } of invoices) {
    if (left === 0n) break
    const most = toThousandths(remaining)
    const share = left < most ? left : most
    shares.set(id, toAmount(share))
    left -= share
  }
  return shares
}

/** Both are YYYY-MM-DD, so the order of the text is the order of the days. */
export function checkPaymentDate(date: string, today = todayInShop()) {
  if (date === '') return 'اختر تاريخ الدفعة'
  if (date > today) return 'تاريخ الدفعة لا يمكن أن يكون في المستقبل'
}
