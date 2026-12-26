import { useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { Link, useNavigate, useParams } from 'react-router'
import { Alert } from '../components/Alert.tsx'
import { Badge } from '../components/Badge.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { CustomerLink } from '../components/CustomerLink.tsx'
import { Fact } from '../components/Fact.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { MovementAmount, MovementNote, ReceiptNo } from '../components/MovementLine.tsx'
import { Section } from '../components/Section.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { isId } from '../ids.ts'
import { invoiceName, isOldDebt, statusWords } from '../invoice-words.ts'
import { BackToAccount } from '../layout/BackToAccount.tsx'
import { Page } from '../layout/Page.tsx'
import { methodNames } from '../payment-methods.ts'
import { usePermission } from '../permissions.ts'
import { formatDate, formatMoment, todayInShop } from '../shop-date.ts'
import { NotFoundPage } from './NotFoundPage.tsx'
import {
  PaymentButtons,
  PaymentChangeStep,
  type Notice,
  type PaymentChange,
} from './PaymentChange.tsx'
import {
  hasPayments,
  useInvoice,
  type Invoice,
  type Item,
  type Receipt,
  type Voided,
  type VoidedReceipt,
} from './use-invoice.ts'
import { PdfDownload } from './PdfDownload.tsx'
import { VoidInvoice } from './VoidInvoice.tsx'

/** One invoice: what was sold, what was paid, and what remains. */
export function InvoicePage() {
  const { id = '' } = useParams()
  if (!isId(id)) return <NotFoundPage />
  // The replacement of a voided invoice opens on the same route
  return <InvoiceView key={id} id={id} />
}

function InvoiceView({ id }: { id: string }) {
  const { invoice, failure, reload } = useInvoice(id)
  const canPay = usePermission('PAYMENTS:create')
  const canEdit = usePermission('INVOICES:edit')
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

  function closeChange() {
    flushSync(() => setChange(null))
    change?.opener.focus()
  }

  return (
    <Page
      title={invoiceName(invoice, invoice.invoiceNo)}
      back={
        <div className="flex flex-col gap-4">
          <BackToAccount id={invoice.customerId} name={invoice.customerName} />
          <Link
            to="/invoices"
            className="-my-2 inline-flex min-h-11 items-center self-start font-medium"
          >
            كل الفواتير
          </Link>
        </div>
      }
      badge={<StatusBadge invoice={invoice} />}
      subtitle={
        <>
          <CustomerLink id={invoice.customerId} name={invoice.customerName} />، {datesOf(invoice)}
        </>
      }
      action={
        !voided && (
          <div className="flex flex-wrap items-start gap-3">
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
            <PdfDownload path={`/api/invoices/${invoice.id}/pdf`} variant="secondary" />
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
      {voided && <VoidedCard voided={voided} name={(number) => invoiceName(invoice, number)} />}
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
                payments.length > 0
                  ? [...paymentColumns, actionColumn(startChange)]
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
      {change && <PaymentChangeStep change={change} onDone={show} onClose={closeChange} />}
    </Page>
  )
}

// ---- words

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

function StatusBadge({ invoice }: { invoice: Invoice }) {
  const { tone, word } = statusWords(invoice)
  return (
    <Badge tone={tone} large>
      {word}
    </Badge>
  )
}

// ---- parts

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
            <InvoiceLink id={replaces.id} name={invoiceName(invoice, replaces.invoiceNo)} />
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
        <ReceiptNo number={row.receiptNo} />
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
    cell: (row) => (
      <MovementAmount amount={row.amount} voided={isVoidedReceipt(row)} className="font-semibold" />
    ),
  },
  {
    key: 'after',
    header: 'المتبقي بعدها (د.أ)',
    cell: (row) =>
      isVoidedReceipt(row) ? null : <Money amount={row.remainingAfter} currency={false} />,
  },
]

function PaymentNote({ row }: { row: PaymentRow }) {
  const other = isVoidedReceipt(row) ? row.replacementNo : row.replacesNo
  const reference = other !== null && <ReceiptNo number={other} />
  return isVoidedReceipt(row) ? (
    <MovementNote voidReason={row.reason} replacement={reference} />
  ) : (
    <MovementNote voidReason={null} replaces={reference} />
  )
}

const actionColumn = (onStart: (change: PaymentChange) => void): LedgerColumn<PaymentRow> => ({
  key: 'action',
  header: 'الإجراء',
  cell: (row) => (isVoidedReceipt(row) ? null : <PaymentButtons payment={row} onStart={onStart} />),
})
