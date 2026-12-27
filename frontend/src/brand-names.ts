/** A line of GET and PUT /api/brand-names. */
export type BrandNames = {
  brand: string
  /** With a comma between them, or empty. */
  names: string
  /** Sent back with a change, so that the server notices a change made since. */
  version: number
  /** False when no product has this brand any more. */
  used: boolean
}

/**
 * The same rules and messages as BrandNamesRules.java, so a mistake shows before sending. The
 * server decides, and also leaves out a name that a search takes for the same as another one.
 */
export function checkBrandNames(typed: string) {
  const names = typed
    .split(/[،,؛;\r\n]/)
    .map((name) => name.trim())
    .filter(Boolean)
  if (new Set(names).size > 10) return '10 أسماء على الأكثر لكل شركة'
  if (names.some((name) => name.length > 50))
    return 'كل اسم 50 حرفًا على الأكثر. افصل بين الأسماء بفاصلة'
}
