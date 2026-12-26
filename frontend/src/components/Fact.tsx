import type { ReactNode } from 'react'

type FactProps = { label: string; className?: string; children: ReactNode }

/** One line of a <dl>: a small label above its value. */
export function Fact({ label, className = '', children }: FactProps) {
  return (
    <div className={`min-w-0 ${className}`}>
      <dt className="text-sm text-muted">{label}</dt>
      <dd className="wrap-anywhere">{children}</dd>
    </div>
  )
}
