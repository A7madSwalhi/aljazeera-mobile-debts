import { useId, type ReactNode, type Ref } from 'react'
import { Card } from './Card.tsx'

type SectionProps = {
  title: string
  /** To bring it into view. */
  ref?: Ref<HTMLElement>
  children: ReactNode
}

/** A table with its heading above the frame. */
export function Section({ title, ref, children }: SectionProps) {
  const titleId = useId()
  return (
    <section ref={ref} aria-labelledby={titleId} className="flex scroll-mt-4 flex-col gap-3">
      <h2 id={titleId} className="text-2xl">
        {title}
      </h2>
      <Card flush>{children}</Card>
    </section>
  )
}
