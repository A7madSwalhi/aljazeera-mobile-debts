import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { Badge } from '../components/Badge.tsx'
import { Card } from '../components/Card.tsx'
import { CustomerLink } from '../components/CustomerLink.tsx'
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

type AgeingLine = {
  id: number
  fullName: string
  upTo30: string
  from31To60: string
  over60: string
  /** The sum of the three. */
  remaining: string
  late: boolean
}

type InvoiceLine = {
  id: number
  invoiceNo: number
  type: InvoiceType
  invoiceDate: string
  customerId: number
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
  customerId: number
  customerName: string
  invoices: { id: number; invoiceNo: number; type: InvoiceType }[]
  method: PaymentMethod
  amount: string
}

export type InvoiceWithDetails = {
  invoice: InvoiceLine
  /** Empty for an old debt. */
  items: {
    id: number
    description: string
    quantity: number
    unitPrice: string
    lineTotal: string
  }[]
  /** Each with the part that went to this invoice. Null for a reader who may not see payments. */
  payments:
    | { id: number; receiptNo: number; method: PaymentMethod; paidAt: string; amount: string }[]
    | null
}

type InvoiceTotals = {
  invoiceCount: number
  totalAmount: string
  discount: string
  paid: string
  remaining: string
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
  | Of<'invoices', InvoiceTotals, InvoiceLine>
  | Of<'collection', { amount: string; cash: string; cliq: string; other: string }, PaymentLine>
  | Of<
      'ageing',
      { upTo30: string; from31To60: string; over60: string; remaining: string },
      AgeingLine
    >
  | Of<'customer-details', InvoiceTotals, InvoiceWithDetails>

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
    case 'customer-details':
      return [
        ['عدد الفواتير', totals.invoiceCount],
        // Otherwise the lines are more than their number
        ...(total > totals.invoiceCount
          ? [['ديون قديمة', total - totals.invoiceCount] satisfies [string, number]]
          : []),
        ['المجموع', totals.totalAmount],
        // Not in the design of the details
        ...(type === 'invoices' ? [['الخصم', totals.discount] satisfies [string, string]] : []),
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
    case 'ageing':
      return [
        ['مجموع الديون', totals.remaining],
        ['حتى 30 يومًا', totals.upTo30],
        ['31 إلى 60 يومًا', totals.from31To60],
        ['أكثر من 60 يومًا', totals.over60],
      ]
  }
}

// ---- tables

type ReportTableProps = { report: Exclude<Report, { type: 'customer-details' }> }

/** For every report that is one table. */
export function ReportTable({ report }: ReportTableProps) {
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
    case 'ageing':
      return (
        <LedgerTable
          caption="تقرير أعمار الديون"
          className="tablet:min-w-205"
          columns={ageingColumns}
          rows={report.items}
          rowKey={(customer) => customer.id}
        />
      )
  }
}

const money = (amount: string) => <Money amount={amount} currency={false} />
const bold = (amount: string) => <Money amount={amount} currency={false} className="font-bold" />
const day = (date: string) => <span className="tabular-nums">{formatDate(date)}</span>
const lateBadge = (late: boolean) => (late ? <Badge tone="warn">متأخر</Badge> : null)

const customerColumns: LedgerColumn<CustomerLine>[] = [
  {
    key: 'customer',
    header: 'الزبون',
    rowHeader: true,
    className: 'tablet:w-[20%]',
    cell: ({ id, fullName }) => <CustomerLink id={id} name={fullName} />,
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
  { key: 'status', header: 'الحالة', cell: ({ late }) => lateBadge(late) },
]

const ageingColumns: LedgerColumn<AgeingLine>[] = [
  {
    key: 'customer',
    header: 'الزبون',
    rowHeader: true,
    className: 'tablet:w-[24%]',
    cell: ({ id, fullName }) => <CustomerLink id={id} name={fullName} />,
  },
  { key: 'upTo30', header: 'حتى 30 يومًا', cell: ({ upTo30 }) => money(upTo30) },
  { key: 'from31To60', header: '31 إلى 60 يومًا', cell: ({ from31To60 }) => money(from31To60) },
  { key: 'over60', header: 'أكثر من 60 يومًا', cell: ({ over60 }) => money(over60) },
  { key: 'total', header: 'المجموع (د.أ)', cell: ({ remaining }) => bold(remaining) },
  { key: 'status', header: 'الحالة', cell: ({ late }) => lateBadge(late) },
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
    cell: ({ customerId, customerName }) => <CustomerLink id={customerId} name={customerName} />,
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
    cell: ({ customerId, customerName }) => <CustomerLink id={customerId} name={customerName} />,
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
      {isOldDebt && (
        <>
          {' '}
          <span className="text-sm text-muted">دين قديم</span>
        </>
      )}
    </>
  )
  const layout = 'inline-flex flex-wrap items-center gap-x-2'
  return link ? (
    <Link
      to={`/invoices/${id}`}
      // In the order of the text, so that who speaks what they see also opens it
      aria-label={isOldDebt ? `${invoiceNo} دين قديم` : `فاتورة ${invoiceNo}`}
      className={`${layout} min-h-11 min-w-11`}
    >
      {text}
    </Link>
  ) : (
    <span className={layout}>{text}</span>
  )
}
