import { toAmountText, toLatinDigits } from './components/digits.ts'

/**
 * The same rules and messages as ProductRules.java, so a mistake shows before sending. The server
 * decides. Each check returns the message of the problem, or undefined.
 */

export const normalizeBarcode = (barcode: string) => toLatinDigits(barcode).replace(/\s/g, '')

/** Checked as text, never as a number: at most three decimals, and more than zero. */
const isPositiveAmount = (amount: string) => {
  const text = toAmountText(amount)
  return /^\d{1,9}(\.\d{1,3})?$/.test(text) && /[1-9]/.test(text)
}

export function checkProductName(name: string) {
  const length = name.trim().length
  if (length === 0) return 'اكتب اسم السلعة'
  if (length > 200) return 'الاسم 200 حرف على الأكثر'
}

export function checkBrand(brand: string) {
  if (brand.trim().length > 50) return 'اسم الشركة 50 حرفًا على الأكثر'
}

export function checkBarcode(barcode: string) {
  if (normalizeBarcode(barcode).length > 50) return 'الباركود 50 حرفًا على الأكثر'
}

export function checkPrice(price: string) {
  if (!isPositiveAmount(price)) return 'أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى'
}

/** Only for a product in a card category (BR-24). */
export function checkFaceValue(faceValue: string) {
  if (!isPositiveAmount(faceValue)) return 'أدخل قيمة رصيد أكبر من صفر، بثلاث منازل عشرية كحد أقصى'
}
