import { useEffect, useId, useRef, useState, type ReactNode } from 'react'
import { flushSync } from 'react-dom'
import { Link, useParams } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Badge } from '../components/Badge.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
import { formatDate, formatMoment, todayInShop } from '../shop-date.ts'
import { NotFoundPage } from './NotFoundPage.tsx'
import { VoidInvoice } from './VoidInvoice.tsx'

type Item = {
  id: number
  description: string
  /** Null for a user who may not see products. */
  category: string | null
  quantity: number
  unitPrice: string
  listPrice: string | null
  /** For one piece. Null if it was not sold below the original price. */
  discount: string | null
  lineTotal: string
}

type Receipt = {
  id: number
  receiptNo: number
  paidAt: string
  method: 'CASH' | 'CLIQ' | 'OTHER'
  amount: string
  remainingAfter: string
  first: boolean
}

type Voided = {
  at: string
  by: string
  reason: string
  replacement: { id: number; invoiceNo: number } | null
}

/** The answer of GET /api/invoices/{id}. Everything is computed by the server. */
export type Invoice = {
  id: number
  invoiceNo: number
  type: 'SALE' | 'OPENING_BALANCE'
  status: 'UNPAID' | 'PARTIALLY_PAID' | 'PAID' | 'VOIDED'
  customerId: number
  customerName: string
  invoiceDate: string
  dueDate: string | null
  notes: string | null
  totalAmount: string
  /** Null for a voided invoice, as `remaining` is. */
  paid: string | null
  remaining: string | null
  discountTotal: string | null
  items: Item[]
  /** Null for a user who may not see payments. */
  payments: Receipt[] | null
  voided: Voided | null
}

/** One invoice: what was sold, what was paid, and what remains. */
export function InvoicePage() {
  const { id = '' } = useParams()
  // Any longer number is not one of ours, and does not fit in the server
  if (!/^[1-9]\d{0,17}$/.test(id)) return <NotFoundPage />
  // The replacement of a voided invoice opens on the same route
  return <InvoiceView key={id} id={id} />
}

function InvoiceView({ id }: { id: string }) {
  const { invoice, failure, reload } = useInvoice(id)
  const canSeeCustomers = usePermission('CUSTOMERS:view')
  const canPay = usePermission('PAYMENTS:create')
  const canEdit = usePermission('INVOICES:edit')
  const isAdmin = usePermission('ADMIN')
  const noticeBox = useRef<HTMLDivElement>(null)
  const [isVoiding, setVoiding] = useState(false)
  const [notice, setNotice] = useState<Notice | null>(null)

  /** With the invoice as it is now, because the buttons may be gone. */
  function show(message: Notice) {
    // Closed first: the dialog gives the focus back, then the message takes it
    flushSync(() => {
      setVoiding(false)
      setNotice(message)
    })
    noticeBox.current?.focus()
    reload()
  }

  if (!invoice) {
    return (
      <Page title="فاتورة">
        <Card>
          {failure ? (
            <ErrorState
              message={failure.message}
              onRetry={failure.status === 404 ? undefined : reload}
            />
          ) : (
            <LoadingState />
          )}
        </Card>
      </Page>
    )
  }

  const { status, voided, payments, items } = invoice
  const isOpen = status === 'UNPAID' || status === 'PARTIALLY_PAID'
  const canVoid = !voided && (isOldDebt(invoice) ? isAdmin : canEdit)
  return (
    <Page
      title={nameOf(invoice, invoice.invoiceNo)}
      back={
        canSeeCustomers && (
          // Leads to the account of the customer once it exists (S-30)
          <Link
            to="/customers"
            className="-my-2 inline-flex min-h-11 items-center self-start font-medium"
          >
            العودة إلى الزبائن
          </Link>
        )
      }
      badge={<StatusBadge invoice={invoice} />}
      subtitle={
        <>
          <bdi>{invoice.customerName}</bdi>، {datesOf(invoice)}
        </>
      }
      action={
        ((isOpen && canPay) || canVoid) && (
          <div className="flex flex-wrap gap-3">
            {isOpen && canPay && (
              <Link
                to={`/payments/new?customer=${invoice.customerId}`}
                className={buttonClass('primary', 'hover:text-paper')}
              >
                تسجيل دفعة
              </Link>
            )}
            {canVoid && (
              <Button
                variant="secondary"
                onClick={() => {
                  // The status tells even a user who may not see the payments
                  if (status !== 'UNPAID') return show({ tone: 'warn', text: HAS_PAYMENTS })
                  setNotice(null)
                  setVoiding(true)
                }}
              >
                {isOldDebt(invoice) ? 'إلغاء الدين' : 'إلغاء الفاتورة'}
              </Button>
            )}
          </div>
        )
      }
    >
      {notice && (
        <div ref={noticeBox} tabIndex={-1} className="outline-none">
          <Alert tone={notice.tone}>{notice.text}</Alert>
        </div>
      )}
      {isVoiding && (
        <VoidInvoice
          invoice={invoice}
          name={`${isOldDebt(invoice) ? 'الدين القديم' : 'الفاتورة'} ${invoice.invoiceNo}`}
          onVoided={(balance) =>
            show({
              tone: 'ok',
              text: (
                <>
                  تم الإلغاء.
                  {balance !== null && (
                    <>
                      {' '}
                      رصيد <bdi>{invoice.customerName}</bdi> الآن <Money amount={balance} />.
                    </>
                  )}
                </>
              ),
            })
          }
          onOutdated={(error) => show({ tone: 'warn', text: error.message })}
          onClose={() => setVoiding(false)}
        />
      )}
      {voided && <VoidedCard voided={voided} name={(number) => nameOf(invoice, number)} />}
      <Summary invoice={invoice} />
      {invoice.type === 'SALE' && (
        <Section title="السلع في الفاتورة">
          <LedgerTable
            caption="السلع في الفاتورة"
            columns={
              items.some((item) => item.category !== null)
                ? itemColumns
                : itemColumns.filter((column) => column.key !== 'category')
            }
            rows={items}
            rowKey={(item) => item.id}
          />
        </Section>
      )}
      {payments && (
        <Section title={isOldDebt(invoice) ? 'الدفعات على هذا الدين' : 'الدفعات على هذه الفاتورة'}>
          {payments.length > 0 ? (
            <LedgerTable
              caption="الدفعات"
              columns={paymentColumns}
              rows={payments}
              rowKey={(payment) => payment.id}
            />
          ) : (
            <EmptyState message="لا توجد دفعات." />
          )}
        </Section>
      )}
    </Page>
  )
}

type Notice = { tone: 'ok' | 'warn'; text: ReactNode }

/** BR-06, in the words of the server. */
const HAS_PAYMENTS = 'لا يمكن إلغاء الفاتورة لأن عليها دفعات. ألغِ دفعاتها أولًا من حساب الزبون.'

function useInvoice(id: string) {
  const [invoice, setInvoice] = useState<Invoice | null>(null)
  const [failure, setFailure] = useState<{ status: number; message: string } | null>(null)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api.get<Invoice>(`/api/invoices/${id}`, request.signal).then(setInvoice, (error: unknown) => {
      if (request.signal.aborted) return
      setFailure(
        error instanceof ApiError
          ? { status: error.status, message: error.message }
          : { status: 0, message: String(error) },
      )
    })
    return () => request.abort()
  }, [id, attempt])

  function reload() {
    setFailure(null)
    setAttempt(attempt + 1)
  }

  return { invoice, failure, reload }
}

// ---- words

const isOldDebt = ({ type }: Invoice) => type === 'OPENING_BALANCE'

const nameOf = (invoice: Invoice, number: number) =>
  `${isOldDebt(invoice) ? 'دين قديم' : 'فاتورة'} ${number}`

function datesOf(invoice: Invoice) {
  const date = formatDate(invoice.invoiceDate)
  if (isOldDebt(invoice)) return `تاريخ الدين ${date}`
  return `تاريخ الفاتورة ${date}، ${dueText(invoice.dueDate)}`
}

function dueText(dueDate: string | null) {
  if (!dueDate) return 'دون تاريخ استحقاق'
  // Both are YYYY-MM-DD. On the day itself it is not late yet (BR-21)
  return `${dueDate < todayInShop() ? 'استحقت في' : 'تستحق في'} ${formatDate(dueDate)}`
}

const methods: Record<Receipt['method'], string> = { CASH: 'نقدًا', CLIQ: 'كليك', OTHER: 'أخرى' }

/** Of an invoice, and of an old debt, whose name is masculine. */
const statuses = {
  UNPAID: ['warn', 'غير مدفوعة', 'غير مدفوع'],
  PARTIALLY_PAID: ['warn', 'مدفوعة جزئيًا', 'مدفوع جزئيًا'],
  PAID: ['ok', 'مسددة', 'مسدد'],
  VOIDED: ['danger', 'ملغاة', 'ملغى'],
} as const

function StatusBadge({ invoice }: { invoice: Invoice }) {
  const [tone, ofInvoice, ofDebt] = statuses[invoice.status]
  return (
    <Badge tone={tone} large>
      {isOldDebt(invoice) ? ofDebt : ofInvoice}
    </Badge>
  )
}

// ---- parts

function Section({ title, children }: { title: string; children: ReactNode }) {
  const titleId = useId()
  return (
    <section aria-labelledby={titleId} className="flex flex-col gap-3">
      <h2 id={titleId} className="text-2xl">
        {title}
      </h2>
      <Card flush>{children}</Card>
    </section>
  )
}

type FactProps = { label: string; className?: string; children: ReactNode }

function Fact({ label, className = '', children }: FactProps) {
  return (
    <div className={`min-w-0 ${className}`}>
      <dt className="text-sm text-muted">{label}</dt>
      <dd className="wrap-anywhere">{children}</dd>
    </div>
  )
}

function Summary({ invoice }: { invoice: Invoice }) {
  const { remaining, totalAmount, paid, discountTotal, notes } = invoice
  return (
    <Card>
      <dl className="flex flex-wrap items-end gap-x-14 gap-y-4">
        {remaining !== null && (
          <Fact label="المتبقي">
            <Money amount={remaining} className="text-[min(40px,9.5vw)] leading-tight font-bold" />
          </Fact>
        )}
        <Fact label={isOldDebt(invoice) ? 'مجموع الدين' : 'مجموع الفاتورة'}>
          <Money amount={totalAmount} className="text-2xl font-bold" />
        </Fact>
        {paid !== null && (
          <Fact label="المدفوع">
            <Money amount={paid} className="text-2xl font-bold" />
          </Fact>
        )}
        {discountTotal !== null && (
          <Fact label="مجموع الخصم">
            <Money amount={discountTotal} className="text-2xl font-bold" />
          </Fact>
        )}
        {notes && (
          <Fact label="ملاحظة" className="basis-full">
            {notes}
          </Fact>
        )}
      </dl>
    </Card>
  )
}

type VoidedCardProps = { voided: Voided; name: (number: number) => string }

function VoidedCard({ voided: { at, by, reason, replacement }, name }: VoidedCardProps) {
  return (
    <Card title="سبب الإلغاء">
      <p className="mb-4 text-lg font-semibold wrap-anywhere">{reason}</p>
      <dl className="flex flex-wrap gap-x-14 gap-y-4">
        <Fact label="من ألغى">
          <bdi>{by}</bdi>
        </Fact>
        <Fact label="وقت الإلغاء">{formatMoment(at)}</Fact>
        {replacement && (
          <Fact label="البديل">
            <Link
              to={`/invoices/${replacement.id}`}
              className="inline-flex min-h-11 items-center font-semibold"
            >
              {name(replacement.invoiceNo)}
            </Link>
          </Fact>
        )}
      </dl>
    </Card>
  )
}

const itemColumns: LedgerColumn<Item>[] = [
  {
    key: 'item',
    header: 'السلعة',
    rowHeader: true,
    className: 'tablet:w-[34%]',
    cell: ({ description, discount }) => (
      <div className="flex min-w-0 flex-wrap items-center gap-x-2.5 gap-y-1 text-start wrap-anywhere">
        <bdi className="min-w-0">{description}</bdi>
        {discount !== null && <Badge tone="warn">خصم</Badge>}
      </div>
    ),
  },
  { key: 'category', header: 'التصنيف', cell: ({ category }) => category },
  {
    key: 'quantity',
    header: 'الكمية',
    cell: ({ quantity }) => <span className="tabular-nums">{quantity}</span>,
  },
  { key: 'price', header: 'السعر وقت البيع (د.أ)', cell: (item) => <Price item={item} /> },
  {
    key: 'total',
    header: 'المجموع (د.أ)',
    cell: ({ lineTotal }) => (
      <Money amount={lineTotal} currency={false} className="font-semibold" />
    ),
  },
]

/** BR-20: with the original price and the discount of one piece, if there is one. */
function Price({ item: { unitPrice, listPrice, discount } }: { item: Item }) {
  if (listPrice === null || discount === null) return <Money amount={unitPrice} currency={false} />
  return (
    <div>
      <Money amount={unitPrice} currency={false} className="font-semibold" />
      <div className="text-sm text-muted">
        الأصلي{' '}
        <s>
          <Money amount={listPrice} currency={false} />
        </s>
      </div>
      <div className="text-sm font-semibold text-warn">
        خصم <Money amount={discount} currency={false} /> للقطعة
      </div>
    </div>
  )
}

const paymentColumns: LedgerColumn<Receipt>[] = [
  {
    key: 'receipt',
    header: 'الإيصال',
    rowHeader: true,
    className: 'tablet:w-1/5',
    cell: ({ receiptNo }) => <bdi dir="ltr">R-{receiptNo}</bdi>,
  },
  { key: 'date', header: 'التاريخ', cell: ({ paidAt }) => formatDate(paidAt) },
  {
    key: 'method',
    header: 'طريقة الدفع',
    cell: ({ method, first }) => methods[method] + (first ? '، دفعة أولى' : ''),
  },
  {
    key: 'amount',
    header: 'القيمة (د.أ)',
    cell: ({ amount }) => <Money amount={amount} currency={false} className="font-semibold" />,
  },
  {
    key: 'after',
    header: 'المتبقي بعدها (د.أ)',
    cell: ({ remainingAfter }) => <Money amount={remainingAfter} currency={false} />,
  },
]
