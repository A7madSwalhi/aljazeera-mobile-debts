import { useRef, useState, type ReactNode, type Ref } from 'react'
import { flushSync } from 'react-dom'
import { Link, useParams } from 'react-router'
import { ActiveStatus } from '../components/ActiveStatus.tsx'
import { Alert } from '../components/Alert.tsx'
import { Badge } from '../components/Badge.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Fact } from '../components/Fact.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { MovementAmount, MovementNote, ReceiptNo } from '../components/MovementLine.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { Phone } from '../components/Phone.tsx'
import { Section } from '../components/Section.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { isId } from '../ids.ts'
import { invoiceName, isOldDebt, statusWords } from '../invoice-words.ts'
import { Page } from '../layout/Page.tsx'
import { useDocumentTitle } from '../layout/use-document-title.ts'
import { methodNames } from '../payment-methods.ts'
import { paidPercent } from '../payment-rules.ts'
import { usePermission } from '../permissions.ts'
import { formatDate } from '../shop-date.ts'
import { NotFoundPage } from './NotFoundPage.tsx'
import { OldDebtForm } from './OldDebtForm.tsx'
import {
  PaymentButtons,
  PaymentChangeStep,
  type Notice,
  type PaymentChange,
} from './PaymentChange.tsx'
import {
  useCustomer,
  type AccountPages,
  type CustomerAccount,
  type InvoiceLine,
  type Movement,
  type PageOf,
  type PaymentLine,
} from './use-customer.ts'

/** The account of one customer: what remains, every invoice and payment, and the statement. */
export function CustomerPage() {
  const { id = '' } = useParams()
  if (!isId(id)) return <NotFoundPage />
  return <CustomerView key={id} id={id} />
}

function CustomerView({ id }: { id: string }) {
  const [pages, setPages] = useState<AccountPages>({ invoicesPage: 0, paymentsPage: 0 })
  const { account, failure, reload } = useCustomer(id, pages)
  const canEditPayments = usePermission('PAYMENTS:edit')
  const noticeBox = useRef<HTMLDivElement>(null)
  const oldDebtButton = useRef<HTMLButtonElement>(null)
  const [isAddingDebt, setAddingDebt] = useState(false)
  const [change, setChange] = useState<PaymentChange | null>(null)
  const [notice, setNotice] = useState<Notice | null>(null)

  /** With the account as it is now, because the buttons may be gone. */
  function show(message: Notice) {
    // Closed first: the dialog gives the focus back, then the message takes it
    flushSync(() => {
      setAddingDebt(false)
      setChange(null)
      setNotice(message)
    })
    noticeBox.current?.focus()
    reload()
  }

  function startOldDebt() {
    setNotice(null)
    setChange(null)
    setAddingDebt(true)
  }

  function closeOldDebt() {
    flushSync(() => setAddingDebt(false))
    oldDebtButton.current?.focus()
    // A save whose answer was lost shows now
    reload()
  }

  function startChange(started: PaymentChange) {
    setNotice(null)
    setAddingDebt(false)
    setChange(started)
  }

  function closeChange() {
    flushSync(() => setChange(null))
    change?.opener.focus()
  }

  /** The button of a payment on another page is gone with its row, and so is its form. */
  function openPaymentsPage(paymentsPage: number) {
    setChange(null)
    setPages({ ...pages, paymentsPage })
  }

  if (!account) {
    return (
      <Page title="حساب الزبون" back={backToCustomers}>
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

  const { invoices, payments, statement } = account
  return (
    <>
      {backToCustomers}
      <Summary account={account} oldDebtButton={oldDebtButton} onAddOldDebt={startOldDebt} />
      {notice && (
        <div ref={noticeBox} tabIndex={-1} className="outline-none">
          <Alert tone={notice.tone}>{notice.text}</Alert>
        </div>
      )}
      {failure && (
        // What is shown is from before
        <Card>
          <ErrorState message={failure.message} onRetry={reload} />
        </Card>
      )}
      {isAddingDebt && (
        <OldDebtForm
          customer={account}
          onClose={closeOldDebt}
          onSaved={({ amount, date }) =>
            show({
              tone: 'ok',
              text: (
                <>
                  أُضيف دين قديم بقيمة <Money amount={amount} /> بتاريخ {formatDate(date)}.
                </>
              ),
            })
          }
        />
      )}
      {invoices && (
        <PagedSection
          title="كل الفواتير"
          list={invoices}
          columns={invoiceColumns}
          empty="لا توجد فواتير لهذا الزبون."
          onPage={(invoicesPage) => setPages({ ...pages, invoicesPage })}
        />
      )}
      {payments && (
        <PagedSection
          title="كل الدفعات"
          list={payments}
          columns={
            canEditPayments && payments.items.some((line) => line.voidReason === null)
              ? [...paymentColumns, actionColumn(startChange)]
              : paymentColumns
          }
          empty="لا توجد دفعات."
          onPage={openPaymentsPage}
        />
      )}
      {change && <PaymentChangeStep change={change} onDone={show} onClose={closeChange} />}
      {statement ? (
        <PagedSection
          title="كشف الحساب"
          list={statement}
          columns={statementColumns}
          rowKey={({ type, id: movement }) => `${type}-${movement}`}
          empty="لا توجد حركات."
          onPage={(statementPage) => setPages({ ...pages, statementPage })}
        />
      ) : (
        <Section title="كشف الحساب">
          <EmptyState message="يظهر الكشف لمن يملك مشاهدة الفواتير والدفعات معًا، لأن الرصيد بعد كل حركة يُحسب منهما." />
        </Section>
      )}
    </>
  )
}

const backToCustomers = (
  <Link to="/customers" className="-my-2 inline-flex min-h-11 items-center self-start font-medium">
    العودة إلى الزبائن
  </Link>
)

// ---- the top

type SummaryProps = {
  account: CustomerAccount
  oldDebtButton: Ref<HTMLButtonElement>
  onAddOldDebt: () => void
}

function Summary({ account, oldDebtButton, onAddOldDebt }: SummaryProps) {
  const { id, fullName, phone, active, remaining, invoiced, paid } = account
  const isAdmin = usePermission('ADMIN')
  const canPay = usePermission('PAYMENTS:create') && /[1-9]/.test(remaining)
  // A stopped customer gets only an invoice of a past date, which is for an ADMIN (BR-09, BR-17)
  const canSell = usePermission('INVOICES:create') && (active || isAdmin)
  const percent = invoiced !== null && paid !== null ? paidPercent(paid, invoiced) : null
  useDocumentTitle(`حساب ${fullName}`)

  return (
    <Card>
      <div className="flex flex-col gap-5">
        <div className="flex flex-wrap items-center justify-between gap-5">
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-x-4">
              <h1 className="min-w-0 text-[34px] leading-normal wrap-anywhere">{fullName}</h1>
              {!active && <ActiveStatus active={false} />}
            </div>
            <div className="text-muted">
              <Phone number={phone} />
            </div>
          </div>
          {(canPay || canSell) && (
            <div className="flex flex-wrap gap-3">
              {canPay && (
                <Link
                  to={`/payments/new?customer=${id}`}
                  className={buttonClass('primary', 'hover:text-paper')}
                >
                  تسجيل دفعة
                </Link>
              )}
              {canSell && (
                <Link to={`/invoices/new?customer=${id}`} className={buttonClass('secondary')}>
                  فاتورة جديدة
                </Link>
              )}
              {isAdmin && (
                <Button ref={oldDebtButton} variant="secondary" onClick={onAddOldDebt}>
                  إضافة دين قديم
                </Button>
              )}
            </div>
          )}
        </div>
        {!active && (
          <p className="text-warn">
            الزبون موقوف، وحسابه وكشفه محفوظان.{' '}
            {isAdmin
              ? 'تُقبل له فاتورة أو دين قديم بتاريخ قبل اليوم فقط.'
              : 'لا تُسجل له فواتير جديدة.'}
          </p>
        )}
        <div className="flex flex-wrap items-end gap-x-14 gap-y-4 border-t border-line pt-5">
          <dl className="flex min-w-0 flex-wrap items-end gap-x-14 gap-y-4">
            <Fact label="المتبقي عليه">
              <Money
                amount={remaining}
                className="text-[min(48px,9.5vw)] leading-tight font-bold"
              />
            </Fact>
            {invoiced !== null && (
              <Fact label="مجموع فواتيره">
                <Money amount={invoiced} className="text-2xl font-bold" />
              </Fact>
            )}
            {paid !== null && (
              <Fact label="المدفوع">
                <Money amount={paid} className="text-2xl font-bold" />
              </Fact>
            )}
          </dl>
          {percent !== null && (
            <div className="flex-[1_1_220px]">
              <p className="text-sm text-muted">سدّد {percent}% من فواتيره</p>
              <div aria-hidden="true" className="mt-2.5 h-2.5 overflow-hidden rounded-full bg-line">
                <div className="h-full bg-ok" style={{ width: `${percent}%` }} />
              </div>
            </div>
          )}
        </div>
      </div>
    </Card>
  )
}

// ---- the lists

type PagedSectionProps<Line> = {
  title: string
  list: PageOf<Line>
  columns: LedgerColumn<Line>[]
  rowKey?: (line: Line) => string | number
  empty: string
  onPage: (page: number) => void
}

function PagedSection<Line extends { id: number }>({
  title,
  list: { items, page, size, total },
  columns,
  rowKey = ({ id }) => id,
  empty,
  onPage,
}: PagedSectionProps<Line>) {
  const section = useRef<HTMLElement>(null)
  return (
    <Section title={title} ref={section}>
      {items.length > 0 ? (
        <LedgerTable caption={title} columns={columns} rows={items} rowKey={rowKey} />
      ) : (
        <EmptyState message={empty} />
      )}
      {total > size && (
        <Pagination
          label={`صفحات ${title}`}
          page={page}
          size={size}
          total={total}
          onChange={(next) => {
            onPage(next)
            // The buttons are under the list, and the next page is read from its top
            section.current?.scrollIntoView({ block: 'start' })
          }}
        />
      )}
    </Section>
  )
}

function InvoiceLink({ id, children }: { id: number; children: ReactNode }) {
  return (
    <Link to={`/invoices/${id}`} className="inline-flex min-h-11 min-w-11 items-center">
      {children}
    </Link>
  )
}

const invoiceReference = (other: { id: number; number: number } | null) =>
  other && <InvoiceLink id={other.id}>{other.number}</InvoiceLink>

const receiptReference = (other: { number: number } | null) =>
  other && <ReceiptNo number={other.number} />

const invoiceColumns: LedgerColumn<InvoiceLine>[] = [
  {
    key: 'invoice',
    header: 'الفاتورة',
    rowHeader: true,
    className: 'tablet:w-[18%]',
    cell: (line) => (
      <div className="min-w-0 text-start wrap-anywhere">
        <InvoiceLink id={line.id}>
          {isOldDebt(line) ? invoiceName(line, line.invoiceNo) : line.invoiceNo}
        </InvoiceLink>
        <MovementNote
          voidReason={line.voidReason}
          voidWord={isOldDebt(line) ? 'ملغى' : 'ملغاة'}
          replaces={invoiceReference(line.replaces)}
          replacement={invoiceReference(line.replacement)}
        />
      </div>
    ),
  },
  { key: 'date', header: 'التاريخ', cell: ({ invoiceDate }) => formatDate(invoiceDate) },
  {
    key: 'items',
    header: 'السلع',
    className: 'tablet:w-[28%]',
    cell: (line) => (
      <div className="flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1 wrap-anywhere">
        <span className="min-w-0">
          {isOldDebt(line) ? (line.notes ?? 'رصيد من الدفتر') : line.items.join('، ')}
        </span>
        {line.discounted && <Badge tone="warn">فيها خصم</Badge>}
      </div>
    ),
  },
  {
    key: 'total',
    header: 'المجموع (د.أ)',
    cell: ({ totalAmount, voidReason }) => (
      <MovementAmount amount={totalAmount} voided={voidReason !== null} />
    ),
  },
  {
    key: 'remaining',
    header: 'المتبقي (د.أ)',
    cell: ({ remaining }) =>
      remaining === null ? null : (
        <Money amount={remaining} currency={false} className="font-bold" />
      ),
  },
  {
    key: 'status',
    header: 'الحالة',
    cell: (line) => {
      const { tone, word } = statusWords(line)
      return <Badge tone={tone}>{word}</Badge>
    },
  },
]

const paymentColumns: LedgerColumn<PaymentLine>[] = [
  {
    key: 'receipt',
    header: 'الإيصال',
    rowHeader: true,
    className: 'tablet:w-[22%]',
    cell: ({ receiptNo, first, voidReason, replaces, replacement }) => (
      <div className="min-w-0 text-start wrap-anywhere">
        <ReceiptNo number={receiptNo} />
        <MovementNote
          first={first}
          voidReason={voidReason}
          replaces={receiptReference(replaces)}
          replacement={receiptReference(replacement)}
        />
      </div>
    ),
  },
  { key: 'date', header: 'التاريخ', cell: ({ paidAt }) => formatDate(paidAt) },
  {
    key: 'invoices',
    header: 'على الفاتورة',
    cell: ({ allocations }) => <PaidInvoices allocations={allocations} />,
  },
  { key: 'method', header: 'الطريقة', cell: ({ method }) => methodNames[method] },
  {
    key: 'amount',
    header: 'القيمة (د.أ)',
    cell: ({ amount, voidReason }) => (
      <MovementAmount amount={amount} voided={voidReason !== null} className="font-semibold" />
    ),
  },
]

function PaidInvoices({ allocations }: Pick<PaymentLine, 'allocations'>) {
  const canOpen = usePermission('INVOICES:view')
  return (
    <div className="flex min-w-0 flex-wrap gap-x-3">
      {allocations.map(({ invoiceId, invoiceNo }) =>
        canOpen ? (
          <InvoiceLink key={invoiceId} id={invoiceId}>
            {invoiceNo}
          </InvoiceLink>
        ) : (
          <span key={invoiceId}>{invoiceNo}</span>
        ),
      )}
    </div>
  )
}

const actionColumn = (onStart: (change: PaymentChange) => void): LedgerColumn<PaymentLine> => ({
  key: 'action',
  header: 'الإجراء',
  cell: (payment) =>
    payment.voidReason === null ? <PaymentButtons payment={payment} onStart={onStart} /> : null,
})

const statementColumns: LedgerColumn<Movement>[] = [
  { key: 'date', header: 'التاريخ', cell: ({ date }) => formatDate(date) },
  {
    key: 'movement',
    header: 'الحركة',
    rowHeader: true,
    className: 'tablet:w-2/5',
    cell: (movement) => (
      <div className="min-w-0 font-medium wrap-anywhere">
        <MovementName movement={movement} />
      </div>
    ),
  },
  {
    key: 'amount',
    header: 'القيمة (د.أ)',
    cell: ({ amount, voidReason }) => (
      <MovementAmount amount={amount} voided={voidReason !== null} />
    ),
  },
  {
    key: 'after',
    header: 'الرصيد بعدها (د.أ)',
    cell: ({ balanceAfter, voidReason }) => (
      <Money
        amount={balanceAfter}
        currency={false}
        className={voidReason === null ? 'font-semibold' : 'text-muted'}
      />
    ),
  },
]

function MovementName({ movement }: { movement: Movement }) {
  const { type, number, voidReason, replaces, replacement } = movement
  if (type === 'PAYMENT' || type === 'FIRST_PAYMENT')
    return (
      <>
        {type === 'PAYMENT' ? 'دفعة' : 'دفعة أولى'} <ReceiptNo number={number} />
        <MovementNote
          voidReason={voidReason}
          replaces={receiptReference(replaces)}
          replacement={receiptReference(replacement)}
        />
      </>
    )
  return (
    <>
      {invoiceName({ type }, number)}
      <MovementNote
        voidReason={voidReason}
        voidWord={isOldDebt({ type }) ? 'ملغى' : 'ملغاة'}
        replaces={invoiceReference(replaces)}
        replacement={invoiceReference(replacement)}
      />
    </>
  )
}
