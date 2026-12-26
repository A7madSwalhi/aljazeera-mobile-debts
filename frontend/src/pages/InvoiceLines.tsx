import { Field } from '../components/Field.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { lineTotal, priceDifference } from '../invoice-rules.ts'

/** A product of the invoice, with the text as typed. */
export type InvoiceLine = {
  /** Of the product: it has one line here. */
  id: number
  name: string
  quantity: string
  unitPrice: string
  /** The price of the product when it was last shown. The user may sell for another one (BR-18). */
  listPrice: string
  /** False only for a line of a draft whose product was stopped since. */
  active?: boolean
}

/** Named as in the request. */
export type LineErrors = { productId?: string; quantity?: string; unitPrice?: string }

type InvoiceLinesProps = {
  lines: InvoiceLine[]
  /** Marks a price other than the original one. Not in a past invoice (BR-18). */
  comparesPrices: boolean
  /** By the id of the product. */
  errors: Record<number, LineErrors>
  onEdit: (id: number, change: Partial<Pick<InvoiceLine, 'quantity' | 'unitPrice'>>) => void
  onRemove: (id: number) => void
}

export function InvoiceLines({
  lines,
  comparesPrices,
  errors,
  onEdit,
  onRemove,
}: InvoiceLinesProps) {
  const columns: LedgerColumn<InvoiceLine>[] = [
    {
      key: 'product',
      header: 'السلعة',
      rowHeader: true,
      className: 'tablet:w-[36%]',
      cell: ({ id, name }) => (
        <div className="min-w-0 text-start wrap-anywhere tablet:min-w-28">
          <bdi>{name}</bdi>
          {errors[id]?.productId && (
            <p data-problem tabIndex={-1} role="alert" className="text-base text-danger">
              {errors[id].productId}
            </p>
          )}
        </div>
      ),
    },
    {
      key: 'quantity',
      header: 'الكمية',
      cell: ({ id, name, quantity }) => (
        <Field
          label={`كمية ${name}`}
          hideLabel
          kind="integer"
          className={errors[id]?.quantity ? 'w-28' : 'w-20'}
          value={quantity}
          error={errors[id]?.quantity}
          onChange={(value) => onEdit(id, { quantity: value })}
        />
      ),
    },
    {
      key: 'price',
      header: 'السعر (د.أ)',
      cell: (line) => (
        <div>
          <Field
            label={`سعر ${line.name}`}
            hideLabel
            kind="amount"
            // Wide enough for the whole price, or for the message under it
            className={errors[line.id]?.unitPrice || line.unitPrice.length > 8 ? 'w-36' : 'w-28'}
            value={line.unitPrice}
            error={errors[line.id]?.unitPrice}
            onChange={(value) => onEdit(line.id, { unitPrice: value })}
          />
          {comparesPrices && priceDifference(line) && (
            <p className="mt-1 text-sm font-semibold whitespace-nowrap text-warn">
              الأصلي <Money amount={line.listPrice} currency={false} />
            </p>
          )}
        </div>
      ),
    },
    {
      key: 'total',
      header: 'المجموع',
      cell: (line) => (
        <Money amount={lineTotal(line) ?? '...'} currency={false} className="font-semibold" />
      ),
    },
    {
      key: 'actions',
      header: 'الإجراء',
      cell: ({ id, name }) => (
        <button
          type="button"
          aria-label={`إزالة ${name}`}
          className="min-h-11 min-w-11 cursor-pointer px-3 text-danger underline underline-offset-4"
          onClick={() => onRemove(id)}
        >
          إزالة
        </button>
      ),
    },
  ]
  return (
    <LedgerTable
      caption="سلع الفاتورة"
      className="tablet:min-w-135"
      columns={columns}
      rows={lines}
      rowKey={(line) => line.id}
    />
  )
}
