import type { ReactNode } from 'react'

const tones = {
  ok: 'border-ok-bg bg-ok-bg text-ok',
  warn: 'border-warn-bg bg-warn-bg text-warn',
  danger: 'border-danger bg-sheet text-danger',
}

type AlertProps = {
  tone: keyof typeof tones
  title?: string
  children?: ReactNode
}

export function Alert({ tone, title, children }: AlertProps) {
  return (
    <div
      role={tone === 'ok' ? 'status' : 'alert'}
      // Links take the alert colour: the usual hover colour is too weak on the warn background
      className={`flex flex-col items-start gap-2 border px-4.5 py-3.5 [&_a]:text-current ${tones[tone]}`}
    >
      {title && <strong>{title}</strong>}
      {children && <div>{children}</div>}
    </div>
  )
}
