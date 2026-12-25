import { useId, type ReactNode } from 'react'

type CardProps = {
  title?: string
  /** No inner padding, for a table that touches the frame. */
  flush?: boolean
  className?: string
  children: ReactNode
}

export function Card({ title, flush = false, className = '', children }: CardProps) {
  const titleId = useId()
  return (
    <section
      aria-labelledby={title ? titleId : undefined}
      className={`sheet min-w-0 ${flush ? '' : 'p-5 tablet:p-7'} ${className}`}
    >
      {title && (
        <h2 id={titleId} className={`text-[22px] ${flush ? 'px-5 pt-4' : 'mb-4'}`}>
          {title}
        </h2>
      )}
      {children}
    </section>
  )
}
