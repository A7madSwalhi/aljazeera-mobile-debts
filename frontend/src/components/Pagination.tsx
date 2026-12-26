import { Button } from './Button.tsx'

type PaginationProps = {
  /** Tells the lists of a page with several of them from each other. */
  label?: string
  /** Starts from 0, as in the API. */
  page: number
  size: number
  total: number
  onChange: (page: number) => void
  /** In place of the numbers of the lines. */
  summary?: string
}

export function Pagination({
  label = 'الصفحات',
  page,
  size,
  total,
  onChange,
  summary,
}: PaginationProps) {
  const from = page * size
  const to = Math.min(from + size, total)

  return (
    <nav
      aria-label={label}
      className="flex flex-wrap items-center justify-between gap-3 border-t border-line px-5 py-3.5"
    >
      <p role="status" className="text-muted">
        {summary ?? (total === 0 ? 'لا نتائج' : `من ${from + 1} إلى ${to}، المجموع ${total}`)}
      </p>
      <div className="flex gap-2">
        <Button variant="secondary" disabled={page <= 0} onClick={() => onChange(page - 1)}>
          السابق
        </Button>
        <Button variant="secondary" disabled={to >= total} onClick={() => onChange(page + 1)}>
          التالي
        </Button>
      </div>
    </nav>
  )
}
