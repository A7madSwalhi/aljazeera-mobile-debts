import type { ReactNode } from 'react'

const tones = {
  ok: 'bg-ok-bg text-ok',
  warn: 'bg-warn-bg text-warn',
  danger: 'bg-danger text-paper',
}

type BadgeProps = {
  /** warn: متأخر، خصم، غير مدفوعة، مدفوعة جزئيًا. ok: مسددة. danger: ملغاة. */
  tone: keyof typeof tones
  /** Beside the heading of a page. */
  large?: boolean
  children: ReactNode
}

export function Badge({ tone, large = false, children }: BadgeProps) {
  return (
    <span
      className={`inline-block font-semibold whitespace-nowrap ${large ? 'px-3 py-1' : 'px-2.5 py-0.5 text-sm'} ${tones[tone]}`}
    >
      {children}
    </span>
  )
}
