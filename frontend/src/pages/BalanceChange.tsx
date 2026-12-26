import { Money } from '../components/Money.tsx'

type BalanceChangeProps = { before: string; after: string; afterLabel: string }

/** What the customer owes now and after the operation, before every change of a payment. */
export function BalanceChange({ before, after, afterLabel }: BalanceChangeProps) {
  return (
    <dl className="flex flex-wrap gap-3">
      <Balance label="الرصيد الآن" amount={before} />
      <Balance label={afterLabel} amount={after} />
    </dl>
  )
}

/** Beside each other, or below each other when the amounts are long. */
function Balance({ label, amount }: { label: string; amount: string }) {
  return (
    <div className="flex-[1_1_calc(50%-6px)]">
      <dt className="text-sm text-muted">{label}</dt>
      <dd>
        <Money amount={amount} className="text-2xl font-semibold" />
      </dd>
    </div>
  )
}
