import { expect, it } from 'vitest'
import {
  balanceAfter,
  checkCorrectedAmount,
  checkPaymentAmount,
  checkPaymentDate,
  distribute,
  minutesAgo,
  paidPercent,
  remainingWithout,
  totalRemaining,
  type OpenInvoice,
} from './payment-rules.ts'

const NOT_AN_AMOUNT = 'أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى'

it.each(['0.001', '150', '150.000', '١٥٠٫٠', ' 5.5 '])('accepts %s of 150.000', (typed) => {
  expect(checkPaymentAmount(typed, '150.000')).toBeUndefined()
})

it.each(['', '0', '0.000', '-1', '1.0001', '1,000', 'x'])('refuses %s', (typed) => {
  expect(checkPaymentAmount(typed, '150.000')).toBe(NOT_AN_AMOUNT)
})

// TC-05
it.each(['150.001', '151', '999999999.999'])('refuses %s and says what remains', (typed) => {
  expect(checkPaymentAmount(typed, '150.000')).toBe(
    'المبلغ أكبر من المتبقي على الزبون، وهو 150.000 د.أ',
  )
})

it.each([
  ['50', '150.000', '100.000'],
  ['150', '150.000', '0.000'],
  ['0.001', '150.000', '149.999'],
  // A floating point number would lose the last one
  ['0.001', '12345678901234.567', '12345678901234.566'],
  // Nothing is paid while the amount is wrong
  ['', '150.000', '150.000'],
  ['151', '150.000', '150.000'],
])('after %s of %s remains %s', (typed, remaining, after) => {
  expect(balanceAfter(typed, remaining)).toBe(after)
})

// TC-28
it('names the chosen invoices when the amount is too large for them', () => {
  expect(checkPaymentAmount('110', '110.000', true)).toBeUndefined()
  expect(checkPaymentAmount('120', '110.000', true)).toBe(
    'المبلغ أكبر من المتبقي على الفواتير المختارة، وهو 110.000 د.أ',
  )
  // The rest of the debt stays, also while the amount is wrong
  expect(balanceAfter('50', '150.000', '110.000')).toBe('100.000')
  expect(balanceAfter('120', '150.000', '110.000')).toBe('150.000')
})

// TC-15: 50.000 of a debt that is now 150.000
it('counts what remains without the wrong payment', () => {
  const most = remainingWithout('50.000', '150.000')
  expect(most).toBe('200.000')
  expect(balanceAfter('5', most)).toBe('195.000')
  expect(checkCorrectedAmount('200', most)).toBeUndefined()
  expect(checkCorrectedAmount('200.001', most)).toBe(
    'المبلغ أكبر من المتبقي بعد إلغاء الدفعة، وهو 200.000 د.أ',
  )
  expect(checkCorrectedAmount('0', most)).toBe(NOT_AN_AMOUNT)
})

it.each([
  ['235.000', '385.000', 61],
  ['0.000', '385.000', 0],
  ['385.000', '385.000', 100],
  // Not all of it
  ['384.999', '385.000', 99],
  ['999999999.998', '999999999.999', 99],
  ['0.000', '0.000', null],
])('counts how much is paid: %s of %s', (paid, total, percent) => {
  expect(paidPercent(paid, total)).toBe(percent)
})

const open = (id: number, remaining: string): OpenInvoice => ({
  id,
  invoiceNo: 1000 + id,
  type: 'SALE',
  invoiceDate: '2026-12-01',
  remaining,
})

// The same cases as PaymentDistributionTest.java
it.each<[string, string[], [number, string][]]>([
  [
    '50',
    ['40.000', '110.000'],
    [
      [1, '40.000'],
      [2, '10.000'],
    ],
  ],
  ['40', ['40.000', '110.000'], [[1, '40.000']]],
  ['٠٫٠٠١', ['40.000'], [[1, '0.001']]],
  [
    '150',
    ['40.000', '110.000'],
    [
      [1, '40.000'],
      [2, '110.000'],
    ],
  ],
  [
    '0.3',
    ['0.100', '0.200'],
    [
      [1, '0.100'],
      [2, '0.200'],
    ],
  ],
  ['151', ['40.000', '110.000'], []],
  ['', ['40.000'], []],
  ['5', [], []],
])('distributes %s over %j', (typed, remaining, shares) => {
  const invoices = remaining.map((amount, index) => open(index + 1, amount))
  expect([...distribute(typed, invoices)]).toEqual(shares)
})

it('adds up what remains without a floating point number', () => {
  expect(totalRemaining([])).toBe('0.000')
  expect(totalRemaining([open(1, '0.100'), open(2, '0.200')])).toBe('0.300')
})

it('needs a day that is not in the future', () => {
  expect(checkPaymentDate('2026-12-26', '2026-12-26')).toBeUndefined()
  expect(checkPaymentDate('', '2026-12-26')).toBe('اختر تاريخ الدفعة')
  expect(checkPaymentDate('2026-12-27', '2026-12-26')).toBe(
    'تاريخ الدفعة لا يمكن أن يكون في المستقبل',
  )
})

it.each([
  [0, 'قبل أقل من دقيقة'],
  [1, 'قبل دقيقة'],
  [2, 'قبل دقيقتين'],
  [3, 'قبل 3 دقائق'],
  [5, 'قبل 5 دقائق'],
])('says %s minutes in words', (minutes, words) => {
  expect(minutesAgo(minutes)).toBe(words)
})
