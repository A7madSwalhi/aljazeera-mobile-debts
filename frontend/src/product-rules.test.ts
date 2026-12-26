import { expect, it } from 'vitest'
import {
  checkBarcode,
  checkBrand,
  checkFaceValue,
  checkPrice,
  checkProductName,
  normalizeBarcode,
} from './product-rules.ts'

it.each(['0.001', '8.52', '150', ' ١٥٠٫٥ ', '999999999.999'])('accepts the amount %j', (amount) => {
  expect(checkPrice(amount)).toBeUndefined()
  expect(checkFaceValue(amount)).toBeUndefined()
})

it.each(['', '0', '0.000', '-1', '1.', '.5', '1.0001', '1,000', '1e3', '1000000000', 'abc'])(
  'refuses the amount %j',
  (amount) => {
    expect(checkPrice(amount)).toBe('أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى')
    expect(checkFaceValue(amount)).toBe('أدخل قيمة رصيد أكبر من صفر، بثلاث منازل عشرية كحد أقصى')
  },
)

it('requires a name that fits its column', () => {
  expect(checkProductName('  ')).toBe('اكتب اسم السلعة')
  expect(checkProductName('س'.repeat(200))).toBeUndefined()
  expect(checkProductName('س'.repeat(201))).toBe('الاسم 200 حرف على الأكثر')
})

it('leaves the brand and the barcode optional', () => {
  expect(checkBrand('')).toBeUndefined()
  expect(checkBrand('ش'.repeat(51))).toBe('اسم الشركة 50 حرفًا على الأكثر')
  expect(checkBarcode('')).toBeUndefined()
  expect(checkBarcode('1'.repeat(51))).toBe('الباركود 50 حرفًا على الأكثر')
})

it('sends a barcode with Latin digits and without spaces', () => {
  expect(normalizeBarcode(' ٦ 251000 ABC ')).toBe('6251000ABC')
})
