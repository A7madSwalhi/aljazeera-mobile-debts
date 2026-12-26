import { useId, useRef, useState, type ReactNode } from 'react'
import { flushSync } from 'react-dom'
import { Link, useNavigate, useParams } from 'react-router'
import { Alert } from '../components/Alert.tsx'
import { Badge } from '../components/Badge.tsx'
import { buttonClass, rowButton } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { methodNames } from '../payment-methods.ts'
import { usePermission } from '../permissions.ts'
import { formatDate, formatMoment, todayInShop } from '../shop-date.ts'
import { CorrectPayment } from './CorrectPayment.tsx'
import { NotFoundPage } from './NotFoundPage.tsx'
import {
  hasPayments,
  isInvoiceId,
  useInvoice,
  type Invoice,
  type Item,
  type Receipt,
  type Voided,
  type VoidedReceipt,
} from './use-invoice.ts'
import type { Payment } from './use-payment.ts'
import { VoidInvoice } from './VoidInvoice.tsx'
import { VoidPayment } from './VoidPayment.tsx'

/** One invoice: what was sold, what was paid, and what remains. */
export function InvoicePage() {
  const { id = '' } = useParams()
  if (!isInvoiceId(id)) return <NotFoundPage />
  // The replacement of a voided invoice opens on the same route
  return <InvoiceView key={id} id={id} />
}

function InvoiceView({ id }: { id: string }) {
  const { invoice, failure, reload } = useInvoice(id)
  const canSeeCustomers = usePermission('CUSTOMERS:view')
  const canPay = usePermission('PAYMENTS:create')
  const canEdit = usePermission('INVOICES:edit')
  const canEditPayments = usePermission('PAYMENTS:edit')
  const isAdmin = usePermission('ADMIN')
  const navigate = useNavigate()
  const noticeBox = useRef<HTMLDivElement>(null)
  const [isVoiding, setVoiding] = useState(false)
  const [change, setChange] = useState<PaymentChange | null>(null)
  const [notice, setNotice] = useState<Notice | null>(null)

  /** With the invoice as it is now, because the buttons may be gone. */
  function show(message: Notice) {
    // Closed first: the dialog gives the focus back, then the message takes it
    flushSync(() => {
      setVoiding(false)
      setChange(null)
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

  const { status, voided, payments, voidedPayments, items } = invoice
  const isOpen = status === 'UNPAID' || status === 'PARTIALLY_PAID'
  const canVoid = !voided && (isOldDebt(invoice) ? isAdmin : canEdit)
  // The replacement keeps the day of the sale, and a past day is for an ADMIN only (BR-17)
  const canCorrect =
    canVoid && !isOldDebt(invoice) && (isAdmin || invoice.invoiceDate >= todayInShop())

  /** The status tells about the payments even a user who may not see them. */
  function edit(operation: 'إلغاء' | 'تصحيح', start: () => void) {
    if (status !== 'UNPAID') return show({ tone: 'warn', text: hasPayments(operation) })
    setNotice(null)
    start()
  }

  function startChange(started: PaymentChange) {
    setNotice(null)
    setChange(started)
  }

  function closeCorrection() {
    flushSync(() => setChange(null))
    change?.opener.focus()
  }

  return (
    <Page
      title={nameOf(invoice, invoice.invoiceNo)}
      back={
        <div className="-my-2 flex flex-col items-start font-medium">
          {canSeeCustomers && (
            // Leads to the account of the customer once it exists (S-30)
            <Link to="/customers" className="inline-flex min-h-11 items-center">
              العودة إلى الزبائن
            </Link>
          )}
          <Link to="/invoices" className="inline-flex min-h-11 items-center">
            كل الفواتير
          </Link>
        </div>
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
                to={`/payments/new?customer=${invoice.customerId}&invoice=${invoice.id}`}
                className={buttonClass('primary', 'hover:text-paper')}
              >
                تسجيل دفعة
              </Link>
            )}
            {canCorrect && (
              <Button
                variant="secondary"
                onClick={() =>
                  edit('تصحيح', () => void navigate(`/invoices/${invoice.id}/correct`))
                }
              >
                تصحيح الفاتورة
              </Button>
            )}
            {canVoid && (
              <Button variant="secondary" onClick={() => edit('إلغاء', () => setVoiding(true))}>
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
      {change?.kind === 'void' && (
        <VoidPayment
          id={change.payment.id}
          receiptNo={change.payment.receiptNo}
          onVoided={(payment) =>
            show({
              tone: 'ok',
              text: (
                <>
                  أُلغي الإيصال <bdi dir="ltr">R-{payment.receiptNo}</bdi>.{' '}
                  <BalanceNow payment={payment} />
                </>
              ),
            })
          }
          onOutdated={(error) => show({ tone: 'warn', text: error.message })}
          onClose={() => setChange(null)}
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
          {payments.length + (voidedPayments?.length ?? 0) > 0 ? (
            <LedgerTable
              caption="الدفعات"
              columns={
                canEditPayments && payments.length > 0
                  ? [...paymentColumns, actionColumn(isAdmin, startChange)]
                  : paymentColumns
              }
              rows={[...payments, ...(voidedPayments ?? [])]}
              rowKey={(payment) => payment.id}
            />
          ) : (
            <EmptyState message="لا توجد دفعات." />
          )}
        </Section>
      )}
      {change?.kind === 'correct' && (
        <CorrectPayment
          key={change.payment.id}
          id={change.payment.id}
          receiptNo={change.payment.receiptNo}
          onCorrected={(right) => show({ tone: 'ok', text: corrected(change.payment, right) })}
          onOutdated={(error) => show({ tone: 'warn', text: error.message })}
          onClose={closeCorrection}
        />
      )}
    </Page>
  )
}

/** What the user started on one of the payments. */
type PaymentChange = {
  kind: 'void' | 'correct'
  payment: Receipt
  /** The button, which takes the focus back. */
  opener: HTMLElement
}

function corrected(wrong: Receipt, right: Payment) {
  return (
    <>
      تم التصحيح. أُلغي الإيصال <bdi dir="ltr">R-{wrong.receiptNo}</bdi> وسُجل بدله{' '}
      <bdi dir="ltr">R-{right.receiptNo}</bdi> بقيمة <Money amount={right.amount} />.{' '}
      <BalanceNow payment={right} />
    </>
  )
}

function BalanceNow({ payment: { customerName, customerBalance } }: { payment: Payment }) {
  if (customerBalance === null) return null
  return (
    <>
      رصيد <bdi>{customerName}</bdi> الآن <Money amount={customerBalance} />.
    </>
  )
}

type Notice = { tone: 'ok' | 'warn'; text: ReactNode }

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
  const { remaining, totalAmount, paid, discountTotal, notes, replaces } = invoice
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
        {replaces && (
          <Fact label="بديل عن">
            <InvoiceLink id={replaces.id} name={nameOf(invoice, replaces.invoiceNo)} />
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

function InvoiceLink({ id, name }: { id: number; name: string }) {
  return (
    <Link to={`/invoices/${id}`} className="inline-flex min-h-11 items-center font-semibold">
      {name}
    </Link>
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
            <InvoiceLink id={replacement.id} name={name(replacement.invoiceNo)} />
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

type PaymentRow = Receipt | VoidedReceipt

const isVoidedReceipt = (row: PaymentRow): row is VoidedReceipt => 'reason' in row

const paymentColumns: LedgerColumn<PaymentRow>[] = [
  {
    key: 'receipt',
    header: 'الإيصال',
    rowHeader: true,
    className: 'tablet:w-1/4',
    cell: (row) => (
      <div className="min-w-0 text-start wrap-anywhere">
        <bdi dir="ltr">R-{row.receiptNo}</bdi>
        <PaymentNote row={row} />
      </div>
    ),
  },
  { key: 'date', header: 'التاريخ', cell: ({ paidAt }) => formatDate(paidAt) },
  {
    key: 'method',
    header: 'طريقة الدفع',
    cell: (row) =>
      methodNames[row.method] + (!isVoidedReceipt(row) && row.first ? '، دفعة أولى' : ''),
  },
  {
    key: 'amount',
    header: 'القيمة (د.أ)',
    cell: (row) =>
      isVoidedReceipt(row) ? (
        <s className="text-muted">
          <Money amount={row.amount} currency={false} />
        </s>
      ) : (
        <Money amount={row.amount} currency={false} className="font-semibold" />
      ),
  },
  {
    key: 'after',
    header: 'المتبقي بعدها (د.أ)',
    cell: (row) =>
      isVoidedReceipt(row) ? null : <Money amount={row.remainingAfter} currency={false} />,
  },
]

/** Both sides of a correction name each other (FR-16). */
function PaymentNote({ row }: { row: PaymentRow }) {
  const [note, other] = isVoidedReceipt(row)
    ? [`ملغاة: ${row.reason}`, row.replacementNo]
    : [null, row.replacesNo]
  if (note === null && other === null) return null
  return (
    <div className="text-sm font-normal text-muted">
      {note && <div>{note}</div>}
      {other !== null && (
        <div>
          {note ? 'البديل' : 'بدل'} <bdi dir="ltr">R-{other}</bdi>
        </div>
      )}
    </div>
  )
}

/** The replacement keeps the day, and a past day is for an ADMIN only (BR-17). */
const actionColumn = (
  isAdmin: boolean,
  onStart: (change: PaymentChange) => void,
): LedgerColumn<PaymentRow> => ({
  key: 'action',
  header: 'الإجراء',
  cell: (row) =>
    isVoidedReceipt(row) ? null : (
      <div className="flex flex-wrap gap-2">
        {(isAdmin || row.paidAt >= todayInShop()) && (
          <Button
            variant="secondary"
            className={rowButton}
            onClick={({ currentTarget }) =>
              onStart({ kind: 'correct', payment: row, opener: currentTarget })
            }
          >
            تصحيح <ReceiptName row={row} />
          </Button>
        )}
        <Button
          variant="secondary"
          className={rowButton}
          onClick={({ currentTarget }) =>
            onStart({ kind: 'void', payment: row, opener: currentTarget })
          }
        >
          إلغاء <ReceiptName row={row} />
        </Button>
      </div>
    ),
})

/** For screen readers, which read the button without its row. */
const ReceiptName = ({ row }: { row: PaymentRow }) => (
  <span className="sr-only">الإيصال R-{row.receiptNo}</span>
)
