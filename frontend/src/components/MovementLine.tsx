import type { ReactNode } from 'react'
import { Money } from './Money.tsx'

export const ReceiptNo = ({ number }: { number: number }) => <bdi dir="ltr">R-{number}</bdi>

type MovementNoteProps = {
  first?: boolean
  /** Null for a movement that counts. */
  voidReason: string | null
  /** The word for voided: "ملغى" for an old debt. */
  voidWord?: string
  /** The other side of a correction, by its number. Both sides name each other (FR-16). */
  replaces?: ReactNode
  replacement?: ReactNode
}

/** What is special about an invoice or a payment, in small text under its number. */
export function MovementNote({
  first = false,
  voidReason,
  voidWord = 'ملغاة',
  replaces,
  replacement,
}: MovementNoteProps) {
  if (!first && voidReason === null && !replaces && !replacement) return null
  return (
    <div className="text-sm font-normal text-muted">
      {first && <div>دفعة أولى</div>}
      {voidReason !== null && (
        <div>
          {voidWord}: {voidReason}
        </div>
      )}
      {replacement && <div>البديل {replacement}</div>}
      {replaces && <div>بدل {replaces}</div>}
    </div>
  )
}

type MovementAmountProps = { amount: string; voided: boolean; className?: string }

/** Struck through when it does not count. The note says so to a screen reader. */
export function MovementAmount({ amount, voided, className = '' }: MovementAmountProps) {
  const money = <Money amount={amount} currency={false} className={voided ? '' : className} />
  return voided ? <s className="text-muted">{money}</s> : money
}
