import { useEffect, useRef, useState, type ReactNode } from 'react'

export type LedgerColumn<Row> = {
  key: string
  header: string
  /** Return null for an empty cell: the card layout then leaves its line out. */
  cell: (row: Row) => ReactNode
  /** The column that names the row, such as the customer. */
  rowHeader?: boolean
  /** Left out of the cards, such as the "م" counter. */
  tableOnly?: boolean
  className?: string
}

type LedgerTableProps<Row> = {
  /** Read by screen readers, not shown. */
  caption: string
  columns: readonly LedgerColumn<Row>[]
  rows: readonly Row[]
  rowKey: (row: Row) => string | number
  /** For the table itself, such as a smaller least width beside another card. */
  className?: string
}

/**
 * Roles are written out because the card layout changes `display`,
 * and browsers then stop exposing the table to screen readers.
 */
export function LedgerTable<Row>({
  caption,
  columns,
  rows,
  rowKey,
  className = '',
}: LedgerTableProps<Row>) {
  const scroller = useRef<HTMLDivElement>(null)
  const scrolls = useOverflowsInline(scroller)

  return (
    <div
      ref={scroller}
      className="relative overflow-x-auto"
      // The keyboard can only scroll what it can focus. Not a region: the section around it is one
      // with the same name
      {...(scrolls && { tabIndex: 0, role: 'group', 'aria-label': caption })}
    >
      <table role="table" aria-label={caption} className={`ledger ${className}`}>
        <thead role="rowgroup">
          <tr role="row">
            {columns.map((column) => (
              <th key={column.key} role="columnheader" scope="col">
                {column.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody role="rowgroup">
          {rows.map((row) => (
            <tr key={rowKey(row)} role="row">
              {columns.map((column) => {
                const props = {
                  className: column.className,
                  'data-label': column.header,
                  'data-table-only': column.tableOnly || undefined,
                }
                return column.rowHeader ? (
                  <th key={column.key} role="rowheader" scope="row" {...props}>
                    {column.cell(row)}
                  </th>
                ) : (
                  <td key={column.key} role="cell" {...props}>
                    {column.cell(row)}
                  </td>
                )
              })}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function useOverflowsInline(ref: React.RefObject<HTMLElement | null>): boolean {
  const [overflows, setOverflows] = useState(false)
  useEffect(() => {
    const element = ref.current
    if (!element || typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(() =>
      setOverflows(element.scrollWidth > element.clientWidth),
    )
    observer.observe(element)
    if (element.firstElementChild) observer.observe(element.firstElementChild)
    return () => observer.disconnect()
  }, [ref])
  return overflows
}
