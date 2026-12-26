import { toAmountText, toLatinDigits } from './components/digits.ts'
import { checkPrice } from './product-rules.ts'

/**
 * The same rules and messages as InvoiceRules.java, so a mistake shows before sending. The server
 * decides, and computes the total again. Each check returns the message of the problem, or
 * undefined. Amounts are counted in thousandths with BigInt, never with a floating point number.
 */

/** What fits in the database. */
const MAX_QUANTITY = 2_147_483_647n
const MAX_TOTAL = 999_999_999_999n

/** Null if the text is not a whole number from 1 to the limit. */
export function parseQuantity(typed: string): bigint | null {
  const text = toLatinDigits(typed).trim()
  if (!/^\d{1,10}$/.test(text)) return null
  const quantity = BigInt(text)
  return quantity > 0n && quantity <= MAX_QUANTITY ? quantity : null
}

export function checkQuantity(quantity: string) {
  if (parseQuantity(quantity) === null) return 'أدخل كمية صحيحة أكبر من صفر'
}

export const checkUnitPrice = checkPrice

export const checkInvoiceDate = (date: string, today: string) =>
  checkPastDate('تاريخ الفاتورة', date, today)

/**
 * For an invoice and for an old debt, with the name of the date in the message. Both dates are
 * YYYY-MM-DD, so the order of the text is the order of the days.
 */
export function checkPastDate(name: string, date: string, today: string) {
  if (date === '') return `اختر ${name}`
  if (date > today) return `${name} لا يمكن أن يكون في المستقبل`
  // 26 typed as the year is the year 0026
  if (date < '1900') return 'اكتب سنة التاريخ بأربعة أرقام، مثل 2026'
}

export function checkDueDate(dueDate: string, invoiceDate: string) {
  if (dueDate !== '' && dueDate < invoiceDate) return 'تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة'
}

type Line = { quantity: string; unitPrice: string }

/** Null if the text is not an amount of more than zero. */
function amountThousandths(typed: string): bigint | null {
  if (checkUnitPrice(typed)) return null
  const [whole, decimals = ''] = toAmountText(typed).split('.')
  return BigInt(whole + decimals.padEnd(3, '0'))
}

function lineThousandths({ quantity, unitPrice }: Line): bigint | null {
  const pieces = parseQuantity(quantity)
  const price = amountThousandths(unitPrice)
  return pieces === null || price === null ? null : pieces * price
}

function totalThousandths(lines: Line[]): bigint | null {
  let total = 0n
  for (const line of lines) {
    const amount = lineThousandths(line)
    if (amount === null) return null
    total += amount
  }
  return total
}

function toAmount(thousandths: bigint): string
function toAmount(thousandths: bigint | null): string | null
function toAmount(thousandths: bigint | null) {
  if (thousandths === null) return null
  const digits = String(thousandths).padStart(4, '0')
  return `${digits.slice(0, -3)}.${digits.slice(-3)}`
}

/**
 * BR-18: how far the selling price is from the original one, or null if it is the same or still
 * wrong.
 */
export function priceDifference({ quantity, unitPrice, listPrice }: Line & { listPrice: string }) {
  const price = amountThousandths(unitPrice)
  const original = amountThousandths(listPrice)
  if (price === null || original === null || price === original) return null
  const isDiscount = price < original
  const difference = isDiscount ? original - price : price - original
  return {
    isDiscount,
    unitPrice: toAmount(price),
    perPiece: toAmount(difference),
    total: toAmount(difference * (parseQuantity(quantity) ?? 0n)),
  }
}

/** As text, or null while the quantity or the price is wrong. */
export const lineTotal = (line: Line) => toAmount(lineThousandths(line))

/** As text, or null while any line is wrong. */
export const invoiceTotal = (lines: Line[]) => toAmount(totalThousandths(lines))

export function checkTotal(lines: Line[]) {
  const total = totalThousandths(lines)
  if (total !== null && total > MAX_TOTAL)
    return 'مجموع الفاتورة أكبر من 999999999.999 د.أ. راجع الكميات والأسعار'
}

const isBlank = (typed: string) => toAmountText(typed) === ''

/** Optional, more than zero and less than the total (BR-08). */
export function checkFirstPayment(typed: string, lines: Line[]) {
  if (isBlank(typed)) return
  const paid = amountThousandths(typed)
  if (paid === null) return 'أدخل دفعة أولى صحيحة، أو اترك الحقل فارغًا'
  const total = totalThousandths(lines)
  // Without a total the problem is in the lines
  if (total && paid >= total) return 'الدفعة الأولى يجب أن تكون أقل من مجموع الفاتورة'
}

/** 60 as "60.000", or null when nothing was paid or the text is wrong. */
export const firstPaymentAmount = (typed: string) => toAmount(amountThousandths(typed))

/** The total without the first payment, or null while one of them is wrong. */
export function debtAmount(typed: string, lines: Line[]) {
  const total = totalThousandths(lines)
  if (total === null || checkFirstPayment(typed, lines)) return null
  return toAmount(total - (amountThousandths(typed) ?? 0n))
}
