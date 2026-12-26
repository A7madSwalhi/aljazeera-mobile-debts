/** Amounts are text with three decimals, as on every screen. Counted in thousandths, never as float. */
const thousandths = (amount: string) => BigInt(amount.replace('.', ''))

export function sum(...amounts: string[]): string {
  const total = amounts.reduce((sum, amount) => sum + thousandths(amount), 0n)
  const digits = String(total).padStart(4, '0')
  return `${digits.slice(0, -3)}.${digits.slice(-3)}`
}
