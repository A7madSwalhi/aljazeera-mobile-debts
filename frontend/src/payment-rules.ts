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

/** What the customer would owe if the payment were voided. */
export const remainingWithout = (amount: string, balance: string) =>
  toAmount(toThousandths(balance) + toThousandths(amount))

/** The right amount of a wrong payment. @param most what remains once the wrong one is voided */
export function checkCorrectedAmount(typed: string, most: string) {
  if (exceedsRemaining(typed, most))
    return `المبلغ أكبر من المتبقي بعد إلغاء الدفعة، وهو ${most} د.أ`
  return checkPaymentAmount(typed, most)
}

/**
 * How much of the sales is paid, as a whole number. 100 only when nothing remains. Null without
 * any sale.
 */
export function paidPercent(paid: string, total: string): number | null {
  const [part, whole] = [toThousandths(paid), toThousandths(total)]
  if (whole === 0n) return null
  const rounded = Number((part * 200n + whole) / (whole * 2n))
  return part < whole ? Math.min(rounded, 99) : rounded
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

/** What the payment would do now. The answer of POST /api/payments/preview. */
export type PaymentPreview = {
  customerName: string
  amount: string
  paidAt: string
  balanceBefore: string
  balanceAfter: string
  /** The oldest first. Null for a user who may not see invoices. */
  allocations:
    | (Pick<OpenInvoice, 'invoiceNo' | 'type'> & {
        invoiceId: number
        amount: string
      })[]
    | null
  /** The same amount from the same customer a few minutes ago (BR-11). */
  similarPayment: { receiptNo: number; minutesAgo: number } | null
}

/** The part of the save that says which numbers the user saw, and accepts the warning in them. */
export const acceptanceOf = ({
  paidAt,
  balanceBefore,
  allocations,
  similarPayment,
}: PaymentPreview) => ({
  reviewed: {
    paidAt,
    balance: balanceBefore,
    allocations: allocations && allocations.map(({ invoiceId, amount }) => ({ invoiceId, amount })),
    similarReceiptNo: similarPayment && similarPayment.receiptNo,
  },
  confirmed: similarPayment ? ['SIMILAR_PAYMENT'] : [],
})

export const invoiceTitle = ({ type, invoiceNo }: Pick<OpenInvoice, 'type' | 'invoiceNo'>) =>
  `${type === 'OPENING_BALANCE' ? 'دين قديم' : 'فاتورة'} ${invoiceNo}`

/** @param minutes whole ones, and few: the server tells only of the last five (BR-11) */
export function minutesAgo(minutes: number) {
  if (minutes < 1) return 'قبل أقل من دقيقة'
  if (minutes === 1) return 'قبل دقيقة'
  if (minutes === 2) return 'قبل دقيقتين'
  return `قبل ${minutes} دقائق`
}

/** Both are YYYY-MM-DD, so the order of the text is the order of the days. */
export function checkPaymentDate(date: string, today = todayInShop()) {
  if (date === '') return 'اختر تاريخ الدفعة'
  if (date > today) return 'تاريخ الدفعة لا يمكن أن يكون في المستقبل'
}
