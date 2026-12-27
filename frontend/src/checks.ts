/** What the daily check of the amounts compares. The server explains each one. */
export type DifferenceKind =
  | 'INVOICE_ITEMS'
  | 'PAYMENT_ALLOCATIONS'
  | 'INVOICE_OVERPAID'
  | 'PAYMENT_ON_VOIDED_INVOICE'
  | 'PAYMENT_OF_OTHER_CUSTOMER'
  | 'CUSTOMER_BALANCE'

export type Difference = {
  kind: DifferenceKind
  /** All of them, and `first` has the oldest ones. */
  count: number
  /** The number is null for a customer. */
  first: { id: number; number: number | null; customerId: number; customerName: string }[]
}

/** The answer of GET /api/checks. */
export type Checks = {
  books: {
    checkedAt: string
    /** The check was not completed, so nothing is known about the amounts. */
    failed: boolean
    differences: Difference[]
  }
  clock: {
    now: string
    lastOperationAt: string | null
    /** Clearly earlier than the last operation. */
    behind: boolean
  }
}

export const differenceNames: Record<DifferenceKind, string> = {
  INVOICE_ITEMS: 'فواتير مجموعها لا يساوي سلعها',
  PAYMENT_ALLOCATIONS: 'دفعات توزيعها على الفواتير لا يساوي مبلغها',
  INVOICE_OVERPAID: 'فواتير مدفوع عليها أكثر من مجموعها',
  PAYMENT_ON_VOIDED_INVOICE: 'دفعات محسوبة على فاتورة ملغاة',
  PAYMENT_OF_OTHER_CUSTOMER: 'دفعات محسوبة على فاتورة زبون آخر',
  CUSTOMER_BALANCE: 'زبائن رصيدهم لا يساوي فواتيرهم ناقص دفعاتهم',
}

/** Less than this is usual between two devices that set their own clocks. */
export const DEVICE_CLOCK_TOLERANCE = 10 * 60 * 1000

/**
 * Whether the server and this device clearly disagree about the time. The server took its moment
 * somewhere between the two of the device, so a slow answer is not a difference.
 *
 * @param now of the server
 * @param sentAt by the clock of the device, in milliseconds
 * @param answeredAt as sentAt
 */
export function clocksDiffer(now: string, sentAt: number, answeredAt: number) {
  const server = Date.parse(now)
  return server < sentAt - DEVICE_CLOCK_TOLERANCE || server > answeredAt + DEVICE_CLOCK_TOLERANCE
}
