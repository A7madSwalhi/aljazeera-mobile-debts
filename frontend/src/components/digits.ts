const BIDI_MARKS = /[\u061c\u200e\u200f\u202a-\u202e\u2066-\u2069]/g

/** Arabic digits to Latin ones. Also drops the invisible direction marks that come with pasted text. */
export function toLatinDigits(text: string): string {
  return text
    .replace(BIDI_MARKS, '')
    .replace(/[٠-٩]/g, (digit) => String(digit.charCodeAt(0) - 0x0660))
}

/** ١٥٠٫٥ to 150.5. The result is still text: it is neither validated nor turned into a number. */
export function toAmountText(text: string): string {
  return toLatinDigits(text).replaceAll('٫', '.').trim()
}
