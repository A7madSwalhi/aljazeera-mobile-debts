import { expect, it } from 'vitest'
import { checkAddress, checkCustomerName, checkPhone, normalizePhone } from './customer-rules.ts'

it.each(['0790000101', ' 078 000 0102 ', '٠٧٧ ٠٠٠ ٠١٠٥', '\u202a0790000101\u202c'])(
  'accepts the phone %j',
  (phone) => expect(checkPhone(phone)).toBeUndefined(),
)

it.each(['', '079000010', '07900001011', '0760000101', '+962790000101', '079-0000101'])(
  'refuses the phone %j',
  (phone) => expect(checkPhone(phone)).toBe('أدخل رقم هاتف من 10 أرقام يبدأ بـ 077 أو 078 أو 079'),
)

it('sends a phone as ten Latin digits', () => {
  expect(normalizePhone(' ٠٧٩ 000 ٠١٠١ ')).toBe('0790000101')
})

it('requires a name that fits its column', () => {
  expect(checkCustomerName('  ')).toBe('اكتب اسم الزبون')
  expect(checkCustomerName('م'.repeat(100))).toBeUndefined()
  expect(checkCustomerName('م'.repeat(101))).toBe('الاسم 100 حرف على الأكثر')
})

it('leaves the address optional', () => {
  expect(checkAddress('')).toBeUndefined()
  expect(checkAddress('ع'.repeat(200))).toBeUndefined()
  expect(checkAddress('ع'.repeat(201))).toBe('العنوان 200 حرف على الأكثر')
})
