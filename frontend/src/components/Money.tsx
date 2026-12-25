type MoneyProps = {
  /** Text as it comes from the API, such as "150.000". Never a number. */
  amount: string
  /** Off in a column whose header already says "د.أ". */
  currency?: boolean
  className?: string
}

/** Completes the three decimals as text. Anything unexpected is shown as it is, never rounded. */
function threeDecimals(amount: string): string {
  const match = /^(-?\d+)(?:\.(\d{1,3}))?$/.exec(amount)
  return match ? `${match[1]}.${(match[2] ?? '').padEnd(3, '0')}` : amount
}

export function Money({ amount, currency = true, className = '' }: MoneyProps) {
  return (
    <span className={`whitespace-nowrap tabular-nums ${className}`}>
      <bdi dir="ltr">{threeDecimals(amount)}</bdi>
      {currency && (
        <>
          {' '}
          {/* The same size as the amount in running text, small beside a large total */}
          <span className="text-[min(1em,22px)] font-medium">د.أ</span>
        </>
      )}
    </span>
  )
}
