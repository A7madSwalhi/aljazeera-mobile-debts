import { toLatinDigits } from './components/digits.ts'

/**
 * The same rules and messages as CustomerRules.java, so a mistake shows before sending. The server
 * decides. Each check returns the message of the problem, or undefined.
 */

export const normalizePhone = (phone: string) => toLatinDigits(phone).replace(/\s/g, '')

export function checkCustomerName(fullName: string) {
  const length = fullName.trim().length
  if (length === 0) return 'اكتب اسم الزبون'
  if (length > 100) return 'الاسم 100 حرف على الأكثر'
}

export function checkPhone(phone: string) {
  if (!/^07[789]\d{7}$/.test(normalizePhone(phone)))
    return 'أدخل رقم هاتف من 10 أرقام يبدأ بـ 077 أو 078 أو 079'
}

export function checkAddress(address: string) {
  if (address.trim().length > 200) return 'العنوان 200 حرف على الأكثر'
}
