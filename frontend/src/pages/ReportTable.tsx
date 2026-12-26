import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { Badge } from '../components/Badge.tsx'
import { Card } from '../components/Card.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { methodNames, type PaymentMethod } from '../payment-methods.ts'
import { usePermission } from '../permissions.ts'
import { formatDate } from '../shop-date.ts'
import type { CustomerChoice } from './CustomerPicker.tsx'

type CustomerLine = {
  id: number
  fullName: string
  /** Without the old debts (BR-25). */
  invoiceCount: number
  totalAmount: string
  paid: string
  remaining: string
  /** Null for who never paid, and for a reader who may not see payments. */
  lastPayment: string | null
  late: boolean
}

type InvoiceType = 'SALE' | 'OPENING_BALANCE'

type InvoiceLine = {
  id: number
  invoiceNo: number
  type: InvoiceType
  invoiceDate: string
  customerName: string
  discount: string
  totalAmount: string
  paid: string
  remaining: string
}

type PaymentLine = {
  id: number
  receiptNo: number
  paidAt: string
  customerName: string
  invoices: { id: number; invoiceNo: number; type: InvoiceType }[]
  method: PaymentMethod
  amount: string
}

type Of<Type, Totals, Line> = {
  type: Type
  /** The filters in words. */
  filters: string[]
  customer: CustomerChoice | null
  /** Of the whole report, not of this page. */
  totals: Totals
  items: Line[]
  page: number
  size: number
  total: number
}

/** Every amount is text from the server, which also adds them up. */
export type Report =
  | Of<'customers', { totalAmount: string; paid: string; remaining: string }, CustomerLine>
  | Of<
      'invoices',
      {
        invoiceCount: number
        totalAmount: string
        discount: string
        paid: string
        remaining: string
      },
      InvoiceLine
    >
  | Of<'collection', { amount: string; cash: string; cliq: string; other: string }, PaymentLine>

// ---- totals

export function ReportTotals({ report }: { report: Report }) {
  return (
    <Card>
      <dl aria-label="المجاميع" className="flex flex-wrap items-end gap-x-14 gap-y-4">
        {totalsOf(report).map(([label, value]) => (
          <div key={label}>
            <dt className="text-sm text-muted">{label}</dt>
            <dd className="text-[28px] font-bold tabular-nums">
              {typeof value === 'number' ? value : <Money amount={value} currency={false} />}
            </dd>
          </div>
        ))}
      </dl>
    </Card>
  )
}

/** A number is a count, and text is an amount. */
function totalsOf({ type, totals, total }: Report): [string, string | number][] {
  switch (type) {
    case 'customers':
      return [
        ['عدد الزبائن', total],
        ['مجموع الفواتير', totals.totalAmount],
        ['المدفوع', totals.paid],
        ['المتبقي', totals.remaining],
      ]
    case 'invoices':
      return [
        ['عدد الفواتير', totals.invoiceCount],
        // Otherwise the lines are more than their number
        ...(total > totals.invoiceCount
          ? [['ديون قديمة', total - totals.invoiceCount] satisfies [string, number]]
          : []),
        ['المجموع', totals.totalAmount],
        ['الخصم', totals.discount],
        ['المدفوع', totals.paid],
        ['المتبقي', totals.remaining],
      ]
    case 'collection':
      return [
        ['مجموع التحصيل', totals.amount],
        ['نقدًا', totals.cash],
        ['كليك', totals.cliq],
        // Not in the design, but without it the sum would not be clear
        ...(totals.other === '0.000' ? [] : [['أخرى', totals.other] satisfies [string, string]]),
        ['عدد الدفعات', total],
      ]
  }
}

// ---- tables

export function ReportTable({ report }: { report: Report }) {
  const canSeePayments = usePermission('PAYMENTS:view')
  const canSeeInvoices = usePermission('INVOICES:view')
  const wide = 'tablet:min-w-210'
  switch (report.type) {
    case 'customers':
      return (
        <LedgerTable
          caption="تقرير الزبائن"
          className={wide}
          columns={customerColumns.filter(({ key }) => key !== 'last' || canSeePayments)}
          rows={report.items}
          rowKey={(customer) => customer.id}
        />
      )
    case 'invoices':
      return (
        <LedgerTable
          caption="تقرير الفواتير"
          className={wide}
          columns={invoiceColumns}
          rows={report.items}
          rowKey={(invoice) => invoice.id}
        />
      )
    case 'collection':
      return (
        <LedgerTable
          caption="تقرير التحصيل"
          className="tablet:min-w-190"
          columns={paymentColumns(canSeeInvoices)}
          rows={report.items}
          rowKey={(payment) => payment.id}
        />
      )
  }
}

const money = (amount: string) => <Money amount={amount} currency={false} />
const bold = (amount: string) => <Money amount={amount} currency={false} className="font-bold" />
const day = (date: string) => <span className="tabular-nums">{formatDate(date)}</span>
// Leads to the account of the customer once it exists (S-30)
const name = (fullName: string) => <bdi className="min-w-0 wrap-anywhere">{fullName}</bdi>

const customerColumns: LedgerColumn<CustomerLine>[] = [
  {
    key: 'customer',
    header: 'الزبون',
    rowHeader: true,
    className: 'tablet:w-[20%]',
    cell: ({ fullName }) => name(fullName),
  },
  {
    key: 'count',
    header: 'عدد الفواتير',
    cell: ({ invoiceCount }) => <span className="tabular-nums">{invoiceCount}</span>,
  },
  { key: 'total', header: 'المجموع (د.أ)', cell: ({ totalAmount }) => money(totalAmount) },
  { key: 'paid', header: 'المدفوع (د.أ)', cell: ({ paid }) => money(paid) },
  { key: 'remaining', header: 'المتبقي (د.أ)', cell: ({ remaining }) => bold(remaining) },
  {
    key: 'last',
    header: 'آخر دفعة',
    cell: ({ lastPayment }) => (lastPayment ? day(lastPayment) : 'لم يدفع'),
  },
  {
    key: 'status',
    header: 'الحالة',
    cell: ({ late }) => (late ? <Badge tone="warn">متأخر</Badge> : null),
  },
]

const invoiceColumns: LedgerColumn<InvoiceLine>[] = [
  {
    key: 'number',
    header: 'الفاتورة',
    cell: (invoice) => <InvoiceNumber {...invoice} link />,
  },
  { key: 'date', header: 'التاريخ', cell: ({ invoiceDate }) => day(invoiceDate) },
  {
    key: 'customer',
    header: 'الزبون',
    rowHeader: true,
    className: 'tablet:w-[20%]',
    cell: ({ customerName }) => name(customerName),
  },
  { key: 'discount', header: 'الخصم (د.أ)', cell: ({ discount }) => money(discount) },
  { key: 'total', header: 'المجموع (د.أ)', cell: ({ totalAmount }) => money(totalAmount) },
  { key: 'paid', header: 'المدفوع (د.أ)', cell: ({ paid }) => money(paid) },
  { key: 'remaining', header: 'المتبقي (د.أ)', cell: ({ remaining }) => bold(remaining) },
]

const paymentColumns = (canSeeInvoices: boolean): LedgerColumn<PaymentLine>[] => [
  {
    key: 'receipt',
    header: 'الإيصال',
    cell: ({ receiptNo }) => (
      <bdi dir="ltr" className="font-semibold whitespace-nowrap tabular-nums">
        R-{receiptNo}
      </bdi>
    ),
  },
  { key: 'date', header: 'التاريخ', cell: ({ paidAt }) => day(paidAt) },
  {
    key: 'customer',
    header: 'الزبون',
    rowHeader: true,
    className: 'tablet:w-[24%]',
    cell: ({ customerName }) => name(customerName),
  },
  {
    key: 'invoices',
    header: 'على الفاتورة',
    cell: ({ invoices }) => (
      <span className="flex flex-wrap gap-x-4 max-tablet:justify-end">
        {invoices.map((invoice) => (
          <InvoiceNumber key={invoice.id} {...invoice} link={canSeeInvoices} />
        ))}
      </span>
    ),
  },
  { key: 'method', header: 'طريقة الدفع', cell: ({ method }) => methodNames[method] },
  { key: 'amount', header: 'القيمة (د.أ)', cell: ({ amount }) => bold(amount) },
]

type InvoiceNumberProps = { id: number; invoiceNo: number; type: InvoiceType; link: boolean }

function InvoiceNumber({ id, invoiceNo, type, link }: InvoiceNumberProps) {
  const isOldDebt = type === 'OPENING_BALANCE'
  const text: ReactNode = (
    <>
      <span className="font-semibold tabular-nums">{invoiceNo}</span>
      {isOldDebt && <span className="text-sm text-muted">دين قديم</span>}
    </>
  )
  const layout = 'inline-flex flex-wrap items-center gap-x-2'
  return link ? (
    <Link
      to={`/invoices/${id}`}
      aria-label={`${isOldDebt ? 'دين قديم' : 'فاتورة'} ${invoiceNo}`}
      className={`${layout} min-h-11 min-w-11`}
    >
      {text}
    </Link>
  ) : (
    <span className={layout}>{text}</span>
  )
}
