/** As the server keeps it: one space between the words. */
export const cleanReason = (typed: string) => typed.replace(/\s+/g, ' ').trim()

/**
 * The same rule and messages as VoidReason.java, for voiding and for correcting. The server
 * decides. Returns the message of the problem, or undefined.
 */
export function checkReason(typed: string) {
  const { length } = cleanReason(typed)
  if (length === 0) return 'اكتب السبب'
  if (length > 300) return 'السبب 300 حرف على الأكثر'
}
