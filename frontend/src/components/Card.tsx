import { useId, type ReactNode } from 'react'

type CardProps = {
  title?: string
  /** No inner padding, for a table that touches the frame. */
  flush?: boolean
  /** A button beside the title. */
  action?: ReactNode
  className?: string
  children: ReactNode
}

export function Card({ title, flush = false, action, className = '', children }: CardProps) {
  const titleId = useId()
  return (
    <section
      aria-labelledby={title ? titleId : undefined}
      className={`sheet min-w-0 ${flush ? '' : 'p-5 tablet:p-7'} ${className}`}
    >
      {title && (
        <div
          className={`flex flex-wrap items-center justify-between gap-4 ${flush ? 'px-5 pt-4' : 'mb-4'}`}
        >
          <h2 id={titleId} className="text-[22px]">
            {title}
          </h2>
          {action}
        </div>
      )}
      {children}
    </section>
  )
}
