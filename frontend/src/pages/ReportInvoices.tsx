import { Card } from '../components/Card.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { methodNames } from '../payment-methods.ts'
import { formatDate } from '../shop-date.ts'
import type { InvoiceWithDetails } from './ReportTable.tsx'

/** The details of a customer: every invoice and old debt, with what was sold and what was paid. */
export function ReportInvoices({ invoices }: { invoices: InvoiceWithDetails[] }) {
  return invoices.map((line) => <InvoiceSheet key={line.invoice.id} {...line} />)
}

function InvoiceSheet({ invoice, items, payments }: InvoiceWithDetails) {
  const isOldDebt = invoice.type === 'OPENING_BALANCE'
  const name = `${isOldDebt ? 'دين قديم' : 'فاتورة'} ${invoice.invoiceNo}`
  return (
    <Card flush>
      <div className="flex flex-wrap items-baseline justify-between gap-x-7 gap-y-2 border-b border-line px-5 py-4">
        <h2 className="text-2xl">{name}</h2>
        <p className="flex flex-wrap gap-x-7 gap-y-1">
          <span className="tabular-nums">{formatDate(invoice.invoiceDate)}</span>
          <Amount label="المجموع" amount={invoice.totalAmount} />
          <Amount label="المدفوع" amount={invoice.paid} />
          <Amount label="المتبقي" amount={invoice.remaining} />
        </p>
      </div>
      <div className="flex flex-col gap-4 pt-3 pb-5 tablet:px-5">
        {isOldDebt ? (
          <Note>دين قديم من الدفتر، بلا سلع.</Note>
        ) : (
          <LedgerTable
            caption={`سلع ${name}`}
            className="ledger-plain"
            columns={itemColumns}
            rows={items}
            rowKey={(item) => item.id}
          />
        )}
        {payments &&
          (payments.length > 0 ? (
            <LedgerTable
              caption={`دفعات ${name}`}
              className="ledger-plain"
              columns={paymentColumns}
              rows={payments}
              rowKey={(payment) => payment.id}
            />
          ) : (
            <Note>
              {isOldDebt ? 'لا توجد دفعات على هذا الدين.' : 'لا توجد دفعات على هذه الفاتورة.'}
            </Note>
          ))}
      </div>
    </Card>
  )
}

function Amount({ label, amount }: { label: string; amount: string }) {
  return (
    <span>
      {label} <Money amount={amount} currency={false} className="font-bold" />
    </span>
  )
}

function Note({ children }: { children: string }) {
  return <p className="px-5 text-muted tablet:px-0">{children}</p>
}

const nameWidth = 'tablet:w-[46%]'
const money = (amount: string) => <Money amount={amount} currency={false} />

const itemColumns: LedgerColumn<InvoiceWithDetails['items'][number]>[] = [
  {
    key: 'item',
    header: 'السلعة',
    rowHeader: true,
    className: nameWidth,
    cell: ({ description }) => (
      <bdi className="min-w-0 text-start wrap-anywhere">{description}</bdi>
    ),
  },
  {
    key: 'quantity',
    header: 'الكمية',
    className: 'tablet:w-[14%]',
    cell: ({ quantity }) => <span className="tabular-nums">{quantity}</span>,
  },
  {
    key: 'price',
    header: 'السعر (د.أ)',
    className: 'tablet:w-1/5',
    cell: ({ unitPrice }) => money(unitPrice),
  },
  { key: 'total', header: 'المجموع (د.أ)', cell: ({ lineTotal }) => money(lineTotal) },
]

const paymentColumns: LedgerColumn<NonNullable<InvoiceWithDetails['payments']>[number]>[] = [
  {
    key: 'receipt',
    header: 'الدفعة',
    rowHeader: true,
    className: nameWidth,
    cell: ({ receiptNo }) => <bdi dir="ltr">R-{receiptNo}</bdi>,
  },
  {
    key: 'method',
    header: 'الطريقة',
    className: 'tablet:w-[14%]',
    cell: ({ method }) => methodNames[method],
  },
  {
    key: 'date',
    header: 'التاريخ',
    className: 'tablet:w-1/5',
    cell: ({ paidAt }) => <span className="tabular-nums">{formatDate(paidAt)}</span>,
  },
  { key: 'amount', header: 'القيمة (د.أ)', cell: ({ amount }) => money(amount) },
]
