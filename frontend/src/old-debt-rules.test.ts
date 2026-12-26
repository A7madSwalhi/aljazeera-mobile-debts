import { expect, it } from 'vitest'
import {
  checkDebtAmount,
  checkDebtDate,
  checkDebtNotes,
  checkOptionalDebt,
} from './old-debt-rules.ts'

it.each(['0.001', '40', '٤٠٫٥', '999999999.999'])('accepts the amount %s', (amount) => {
  expect(checkDebtAmount(amount)).toBeUndefined()
})

it.each(['', '0', '0.000', '-5', '1.0001', '1000000000'])('refuses the amount "%s"', (amount) => {
  expect(checkDebtAmount(amount)).toMatch(/أكبر من صفر/)
})

it.each([
  ['', 'اختر تاريخ الدين'],
  ['2026-12-27', 'تاريخ الدين لا يمكن أن يكون في المستقبل'],
  ['2026-12-26', undefined],
  ['1900-01-01', undefined],
  ['0026-12-01', 'اكتب سنة التاريخ بأربعة أرقام، مثل 2026'],
])('checks the date "%s"', (date, message) => {
  expect(checkDebtDate(date, '2026-12-26')).toBe(message)
})

it('checks the length of the note', () => {
  expect(checkDebtNotes('ص'.repeat(500))).toBeUndefined()
  expect(checkDebtNotes('ص'.repeat(501))).toBe('الملاحظة 500 حرف على الأكثر')
})

it('lets a new customer have no old debt, but not a half of one', () => {
  expect(checkOptionalDebt(' ', '', ' ')).toEqual({})
  expect(checkOptionalDebt('', '2025-03-10', '').amount).toMatch(/امسح تاريخه وملاحظته/)
  expect(checkOptionalDebt('', '', 'صفحة 12').amount).toMatch(/امسح تاريخه وملاحظته/)
  expect(checkOptionalDebt('0', '2025-03-10', '').amount).toMatch(/اترك الحقل فارغًا/)
  expect(checkOptionalDebt('40', '', '').date).toBe('اختر تاريخ الدين')
  expect(checkOptionalDebt('40', '2025-03-10', 'ص'.repeat(501)).notes).toMatch(/500 حرف/)
  expect(Object.values(checkOptionalDebt('40', '2025-03-10', '')).some(Boolean)).toBe(false)
})
