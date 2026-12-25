/**
 * The same rules and messages as AccountRules.java, so a mistake shows before sending. The server
 * decides. Each check returns the message of the problem, or undefined.
 */

export const normalizeUsername = (username: string) => username.trim().toLowerCase()

export function checkFullName(fullName: string) {
  const length = fullName.trim().length
  if (length === 0) return 'اكتب الاسم'
  if (length > 100) return 'الاسم 100 حرف على الأكثر'
}

export function checkUsername(username: string) {
  if (!/^[a-z0-9._-]{3,30}$/.test(normalizeUsername(username)))
    return 'اسم المستخدم من 3 إلى 30 حرفًا إنجليزيًا أو رقمًا'
}

export function checkPassword(password: string) {
  if ([...password].length < 10) return 'كلمة السر 10 أحرف على الأقل'
  // The limit of BCrypt is in bytes, and an Arabic letter takes two
  if (new TextEncoder().encode(password).length > 72)
    return 'كلمة السر طويلة. أقصاها 72 حرفًا إنجليزيًا أو 36 حرفًا عربيًا'
}
