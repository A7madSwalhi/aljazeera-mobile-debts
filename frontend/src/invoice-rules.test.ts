import { expect, it } from 'vitest'
import {
  checkDueDate,
  checkFirstPayment,
  checkInvoiceDate,
  checkQuantity,
  checkTotal,
  checkUnitPrice,
  debtAmount,
  firstPaymentAmount,
  invoiceTotal,
  lineTotal,
  parseQuantity,
  priceDifference,
} from './invoice-rules.ts'

const line = (quantity: string, unitPrice: string) => ({ quantity, unitPrice })

it.each([
  ['1', 1n],
  [' 12 ', 12n],
  ['٢٠', 20n],
  ['2147483647', 2147483647n],
])('reads the quantity %s', (typed, quantity) => {
  expect(parseQuantity(typed)).toBe(quantity)
  expect(checkQuantity(typed)).toBeUndefined()
})

it.each(['', '0', '-1', '1.5', '1٫5', '1,000', '1e3', '2147483648', '99999999999999', 'x'])(
  'refuses the quantity "%s"',
  (typed) => {
    expect(parseQuantity(typed)).toBeNull()
    expect(checkQuantity(typed)).toBe('أدخل كمية صحيحة أكبر من صفر')
  },
)

it('refuses a price of zero or with four decimals', () => {
  expect(checkUnitPrice('٦٫٥٥')).toBeUndefined()
  for (const wrong of ['', '0', '0.000', '-1', '1.0001'])
    expect(checkUnitPrice(wrong)).toBe('أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى')
})

// The first one is 0.30000000000000004 with floating point
it.each([
  [line('3', '0.1'), '0.300'],
  [line('3', '0.001'), '0.003'],
  [line('7', '8.519'), '59.633'],
  [line('٢', '٦٫٥٥'), '13.100'],
  [line('1', '999999999.999'), '999999999.999'],
])('multiplies %o exactly', (one, total) => {
  expect(lineTotal(one)).toBe(total)
})

it('adds the lines, and has no total while one of them is wrong', () => {
  expect(invoiceTotal([])).toBe('0.000')
  expect(invoiceTotal([line('1', '199'), line('2', '6.55')])).toBe('212.100')
  expect(invoiceTotal([line('1', '199'), line('', '6.55')])).toBeNull()
  expect(lineTotal(line('1', ''))).toBeNull()
})

// TC-26 and TC-30, then a higher price
it.each([
  [
    '1',
    '170',
    '180.000',
    { isDiscount: true, unitPrice: '170.000', perPiece: '10.000', total: '10.000' },
  ],
  [
    '2',
    '٢٣',
    '25.000',
    { isDiscount: true, unitPrice: '23.000', perPiece: '2.000', total: '4.000' },
  ],
  [
    '3',
    '0.3',
    '0.100',
    { isDiscount: false, unitPrice: '0.300', perPiece: '0.200', total: '0.600' },
  ],
])(
  'finds the difference of %s pieces for %s instead of %s',
  (quantity, unitPrice, listPrice, found) => {
    expect(priceDifference({ quantity, unitPrice, listPrice })).toEqual(found)
  },
)

it.each(['180', '180.0', '١٨٠٫٠٠٠', '', 'x', '0'])('finds no difference in "%s"', (unitPrice) => {
  expect(priceDifference({ quantity: '1', unitPrice, listPrice: '180.000' })).toBeNull()
})

it('refuses a total that the database cannot hold', () => {
  const message = 'مجموع الفاتورة أكبر من 999999999.999 د.أ. راجع الكميات والأسعار'
  expect(checkTotal([line('1', '999999999.999')])).toBeUndefined()
  expect(checkTotal([line('1', '999999999.999'), line('1', '0.001')])).toBe(message)
  expect(checkTotal([line('x', '1')])).toBeUndefined()
})

it('accepts a due date from the day of the invoice', () => {
  expect(checkDueDate('', '2026-12-26')).toBeUndefined()
  expect(checkDueDate('2026-12-26', '2026-12-26')).toBeUndefined()
  expect(checkDueDate('2026-12-25', '2026-12-26')).toBe(
    'تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة',
  )
})

const sale = [line('1', '250'), line('2', '5')]

it.each([
  ['', null, '260.000'],
  [' ', null, '260.000'],
  ['0.001', '0.001', '259.999'],
  ['٦٠', '60.000', '200.000'],
  ['259.999', '259.999', '0.001'],
])('accepts the first payment "%s"', (typed, paid, debt) => {
  expect(checkFirstPayment(typed, sale)).toBeUndefined()
  expect(firstPaymentAmount(typed)).toBe(paid)
  expect(debtAmount(typed, sale)).toBe(debt)
})

it.each(['0', '0.000', '-1', '1.0001', 'x'])('refuses the first payment "%s"', (typed) => {
  expect(checkFirstPayment(typed, sale)).toBe('أدخل دفعة أولى صحيحة، أو اترك الحقل فارغًا')
  expect(debtAmount(typed, sale)).toBeNull()
})

it('refuses a first payment of the total or more', () => {
  for (const typed of ['260', '260.000', '260.001']) {
    expect(checkFirstPayment(typed, sale)).toBe('الدفعة الأولى يجب أن تكون أقل من مجموع الفاتورة')
    expect(debtAmount(typed, sale)).toBeNull()
  }
})

it('leaves the mistake to the lines while there is no total', () => {
  expect(checkFirstPayment('60', [])).toBeUndefined()
  expect(checkFirstPayment('60', [line('', '5')])).toBeUndefined()
  expect(debtAmount('60', [line('', '5')])).toBeNull()
})

it.each([
  ['2026-12-26', undefined],
  ['1900-01-01', undefined],
  ['', 'اختر تاريخ الفاتورة'],
  ['2026-12-27', 'تاريخ الفاتورة لا يمكن أن يكون في المستقبل'],
  ['0026-12-25', 'اكتب سنة التاريخ بأربعة أرقام، مثل 2026'],
])('checks the invoice date "%s"', (date, message) => {
  expect(checkInvoiceDate(date, '2026-12-26')).toBe(message)
})
