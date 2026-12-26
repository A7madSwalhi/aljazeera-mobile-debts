import { expect, it } from 'vitest'
import { balanceAfter, checkPaymentAmount, checkPaymentDate } from './payment-rules.ts'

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

it('needs a day that is not in the future', () => {
  expect(checkPaymentDate('2026-12-26', '2026-12-26')).toBeUndefined()
  expect(checkPaymentDate('', '2026-12-26')).toBe('اختر تاريخ الدفعة')
  expect(checkPaymentDate('2026-12-27', '2026-12-26')).toBe(
    'تاريخ الدفعة لا يمكن أن يكون في المستقبل',
  )
})
