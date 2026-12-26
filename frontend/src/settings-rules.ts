import { checkAddress, normalizePhone } from './customer-rules.ts'
import { parseQuantity } from './invoice-rules.ts'

/**
 * The same rules and messages as SettingsRules.java, so a mistake shows before sending. The server
 * decides. Each check returns the message of the problem, or undefined.
 */

export function checkShopName(shopName: string) {
  const length = shopName.trim().length
  if (length === 0) return 'اكتب اسم المحل'
  if (length > 100) return 'الاسم 100 حرف على الأكثر'
}

/** Optional. Also a landline, unlike the phone of a customer. */
export function checkShopPhone(shopPhone: string) {
  if (!/^(0\d{8,9})?$/.test(normalizePhone(shopPhone))) return 'أدخل رقم هاتف صحيح'
}

export const checkShopAddress = checkAddress

/** From a time field, which is empty until the hours and the minutes are there. */
export function checkBackupTime(backupTime: string) {
  if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(backupTime)) return 'اختر وقت النسخة اليومية'
}

export function checkBackupKeep(backupKeep: string) {
  if (parseQuantity(backupKeep) === null) return 'أدخل عدد نسخ صحيحًا أكبر من صفر'
}

/** A whole number in the same column type as a quantity. */
export function checkLateDays(lateDays: string) {
  if (parseQuantity(lateDays) === null) return 'أدخل عدد أيام صحيحًا أكبر من صفر'
}
