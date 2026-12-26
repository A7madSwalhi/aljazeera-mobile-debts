import { useId, type ReactNode } from 'react'
import { Checkbox } from '../components/Checkbox.tsx'
import { Money } from '../components/Money.tsx'
import { RadioGroup } from '../components/RadioGroup.tsx'
import type { OpenInvoice } from '../payment-rules.ts'
import { formatDate } from '../shop-date.ts'

const modes = { all: 'تلقائي، الأقدم أولًا', chosen: 'أختار الفواتير بنفسي' }

type PaymentInvoicesProps = {
  invoices: OpenInvoice[]
  /** The ids of the chosen ones, or null when the server pays the oldest first. */
  chosenIds: number[] | null
  /** What each invoice gets, by its id. */
  shares: Map<number, string>
  error?: string
  onChange: (chosenIds: number[] | null) => void
  /** The last row of the box. */
  children: ReactNode
}

/** Which invoices the payment goes to (BR-19), and how much each of them gets. */
export function PaymentInvoices({
  invoices,
  chosenIds,
  shares,
  error,
  onChange,
  children,
}: PaymentInvoicesProps) {
  const errorId = useId()

  function toggle(id: number, isChosen: boolean) {
    const others = chosenIds?.filter((one) => one !== id) ?? []
    onChange(isChosen ? [...others, id] : others)
  }

  return (
    <>
      <RadioGroup
        legend="على أي فواتير تُحسب الدفعة؟"
        options={modes}
        value={chosenIds ? 'chosen' : 'all'}
        onChange={(mode) => onChange(mode === 'chosen' ? [] : null)}
      />
      {error && (
        <p id={errorId} role="alert" className="font-semibold text-danger">
          {error}
        </p>
      )}
      <div className="border border-line">
        <ul>
          {invoices.map((invoice) => (
            <li
              key={invoice.id}
              className="flex flex-wrap items-center justify-between gap-x-3.5 gap-y-1 border-b border-line px-4 py-2.5"
            >
              {chosenIds ? (
                <Checkbox
                  className="gap-6! ps-2.5"
                  label={<Description invoice={invoice} />}
                  checked={chosenIds.includes(invoice.id)}
                  aria-invalid={error ? true : undefined}
                  aria-describedby={error ? errorId : undefined}
                  onChange={(isChosen) => toggle(invoice.id, isChosen)}
                />
              ) : (
                <Description invoice={invoice} />
              )}
              {shares.has(invoice.id) && (
                <span className="text-ok">
                  <span className="sr-only">يُدفع منها </span>
                  <Money amount={shares.get(invoice.id)!} className="font-bold" />
                </span>
              )}
            </li>
          ))}
        </ul>
        {children}
      </div>
    </>
  )
}

function Description({
  invoice: { type, invoiceNo, invoiceDate, remaining },
}: {
  invoice: OpenInvoice
}) {
  return (
    <span className="flex flex-col">
      <span className="font-semibold">
        {type === 'OPENING_BALANCE' ? 'دين قديم' : 'فاتورة'} {invoiceNo}
      </span>{' '}
      <span className="text-sm text-muted tabular-nums">
        {formatDate(invoiceDate)}، المتبقي <Money amount={remaining} currency={false} />
      </span>
    </span>
  )
}
