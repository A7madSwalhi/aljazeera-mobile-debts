/** Amounts are counted in thousandths with BigInt, never with a floating point number. */

/** @param amount checked text, such as "150.000" or "5.5" */
export function toThousandths(amount: string): bigint {
  const [whole, decimals = ''] = amount.split('.')
  return BigInt(whole + decimals.padEnd(3, '0'))
}

/** @param thousandths zero or more, or null for an amount that is not known */
export function toAmount(thousandths: bigint): string
export function toAmount(thousandths: bigint | null): string | null
export function toAmount(thousandths: bigint | null) {
  if (thousandths === null) return null
  const digits = String(thousandths).padStart(4, '0')
  return `${digits.slice(0, -3)}.${digits.slice(-3)}`
}
