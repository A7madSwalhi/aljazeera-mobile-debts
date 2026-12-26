import { checkPrice } from './product-rules.ts'
import { todayInShop } from './shop-date.ts'

/**
 * The same rules and messages as OpeningBalanceRules.java, so a mistake shows before sending. The
 * server decides, and it alone knows whether the customer is stopped by now. Each check returns the
 * message of the problem, or undefined.
 */

export function checkDebtAmount(amount: string) {
  if (checkPrice(amount)) return 'أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى'
}

/** Both are YYYY-MM-DD, so the order of the text is the order of the days. */
export function checkDebtDate(date: string, today = todayInShop()) {
  if (date === '') return 'اختر تاريخ الدين'
  if (date > today) return 'تاريخ الدين لا يمكن أن يكون في المستقبل'
  // 26 typed as the year is the year 0026
  if (date < '1900') return 'اكتب سنة التاريخ بأربعة أرقام، مثل 2026'
}

export function checkDebtNotes(notes: string) {
  if (notes.trim().length > 500) return 'الملاحظة 500 حرف على الأكثر'
}

/**
 * The three fields beside a new customer, who may have no old debt. A date or a note without an
 * amount is a mistake, or what was typed would be lost silently.
 */
export function checkOptionalDebt(amount: string, date: string, notes: string) {
  if (amount.trim() === '')
    return date === '' && notes.trim() === ''
      ? {}
      : { amount: 'أدخل مبلغ الدين القديم، أو امسح تاريخه وملاحظته' }
  return {
    amount: checkDebtAmount(amount) && 'أدخل دينًا قديمًا أكبر من صفر، أو اترك الحقل فارغًا',
    date: checkDebtDate(date),
    notes: checkDebtNotes(notes),
  }
}
