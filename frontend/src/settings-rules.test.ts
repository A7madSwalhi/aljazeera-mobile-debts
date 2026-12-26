import { expect, it } from 'vitest'
import {
  checkBackupKeep,
  checkBackupTime,
  checkLateDays,
  checkShopAddress,
  checkShopName,
  checkShopPhone,
} from './settings-rules.ts'

it('requires a name that fits its column', () => {
  expect(checkShopName('  ')).toBe('اكتب اسم المحل')
  expect(checkShopName('م'.repeat(100))).toBeUndefined()
  expect(checkShopName('م'.repeat(101))).toBe('الاسم 100 حرف على الأكثر')
})

it.each(['', '  ', '0790000103', '06 500 0101', '٠٦٥٠٠٠١٠١'])('accepts the phone %j', (phone) =>
  expect(checkShopPhone(phone)).toBeUndefined(),
)

it.each(['06500010', '06500010100', '965000101', '+96265000101', '06-5000101'])(
  'refuses the phone %j',
  (phone) => expect(checkShopPhone(phone)).toBe('أدخل رقم هاتف صحيح'),
)

it('leaves the address optional', () => {
  expect(checkShopAddress('')).toBeUndefined()
  expect(checkShopAddress('ع'.repeat(200))).toBeUndefined()
  expect(checkShopAddress('ع'.repeat(201))).toBe('العنوان 200 حرف على الأكثر')
})

it.each(['1', ' 45 ', '٤٥', '2147483647'])('accepts %j days', (days) =>
  expect([checkLateDays(days), checkBackupKeep(days)]).toEqual([undefined, undefined]),
)

it.each(['', '0', '-1', '1.5', '2147483648', 'شهر'])('refuses %j days', (days) =>
  expect([checkLateDays(days), checkBackupKeep(days)]).toEqual([
    'أدخل عدد أيام صحيحًا أكبر من صفر',
    'أدخل عدد نسخ صحيحًا أكبر من صفر',
  ]),
)

it.each(['00:00', '09:05', '23:59'])('accepts the time %j', (time) =>
  expect(checkBackupTime(time)).toBeUndefined(),
)

it.each(['', '24:00', '9:05', '23:60', '23:00:30'])('refuses the time %j', (time) =>
  expect(checkBackupTime(time)).toBe('اختر وقت النسخة اليومية'),
)
