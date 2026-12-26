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

export function checkDueDate(dueDate: string, invoiceDate: string) {
  // Both are YYYY-MM-DD, so the order of the text is the order of the days
  if (dueDate !== '' && dueDate < invoiceDate) return 'تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة'
}

type Line = { quantity: string; unitPrice: string }

function lineThousandths({ quantity, unitPrice }: Line): bigint | null {
  const pieces = parseQuantity(quantity)
  if (pieces === null || checkUnitPrice(unitPrice)) return null
  const [whole, decimals = ''] = toAmountText(unitPrice).split('.')
  return pieces * BigInt(whole + decimals.padEnd(3, '0'))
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

function toAmount(thousandths: bigint | null): string | null {
  if (thousandths === null) return null
  const digits = String(thousandths).padStart(4, '0')
  return `${digits.slice(0, -3)}.${digits.slice(-3)}`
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
