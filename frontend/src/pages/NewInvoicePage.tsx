import { useEffect, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router'
import { useAnswer } from '../api/use-answer.ts'
import { buttonClass } from '../components/button-class.ts'
import { Card } from '../components/Card.tsx'
import { Money } from '../components/Money.tsx'
import { ErrorState, LoadingState } from '../components/states.tsx'
import { isId } from '../ids.ts'
import type { OpenedDraft } from '../invoice-draft.ts'
import { BackToAccount } from '../layout/BackToAccount.tsx'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
import { FORCED, useCurrentUser } from '../session.ts'
import type { CustomerChoice } from './CustomerPicker.tsx'
import { InvoiceForm, type SavedInvoice } from './InvoiceForm.tsx'
import { useCustomer } from './use-customer.ts'

/**
 * Selling on credit: the form, its review, and the number of the saved invoice. From the account of
 * a customer, who is then in the address and already chosen: /invoices/new?customer=5. From the
 * list of the drafts it goes on with one of them: /invoices/new?draft=7
 */
export function NewInvoicePage({ title }: { title: string }) {
  const [parameters] = useSearchParams()
  const { key } = useLocation()
  const draft = parameters.get('draft') ?? ''
  const id = parameters.get('customer') ?? ''
  // The account is closed to everyone else, who then chooses the customer in the form
  const isFromAccount = usePermission('CUSTOMERS:view') && isId(id)
  // The draft of this address may have been saved again since, so every visit reads it
  if (isId(draft)) return <InvoiceOfDraft key={key} id={draft} title={title} />
  return isFromAccount ? (
    <InvoiceOf key={id} id={id} title={title} />
  ) : (
    <NewInvoice key="" title={title} />
  )
}

function InvoiceOf({ id, title }: { id: string; title: string }) {
  const { account, failure, reload } = useCustomer(id, { invoicesPage: 0, paymentsPage: 0 })
  // As it was when the form opened: another answer must not change what is typed
  if (account) return <NewInvoice title={title} customer={account} />
  return (
    <Page title={title} back={<BackToAccount id={id} />}>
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

function InvoiceOfDraft({ id, title }: { id: string; title: string }) {
  const { answer: draft, failure, reload } = useAnswer<OpenedDraft>(`/api/invoices/drafts/${id}`)
  if (draft) return <NewInvoice title={title} draft={draft} />
  return (
    <Page title={title} action={<DraftsLink />}>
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

const DraftsLink = () => (
  <Link to="/invoices/drafts" className={buttonClass('secondary')}>
    المسودات
  </Link>
)

type NewInvoiceProps = { title: string; customer?: CustomerChoice; draft?: OpenedDraft }

function NewInvoice({ title, customer, draft }: NewInvoiceProps) {
  const navigate = useNavigate()
  const user = useCurrentUser()
  const { key } = useLocation()
  const [visit, setVisit] = useState(key)
  const [saved, setSaved] = useState<SavedInvoice | null>(null)
  const [formNumber, setFormNumber] = useState(0)

  // The menu leads to this same page, and must open an empty form after a save
  if (visit !== key) {
    setVisit(key)
    setSaved(null)
  }

  return (
    <Page
      title={title}
      back={customer && <BackToAccount id={customer.id} name={customer.fullName} />}
      subtitle={
        draft &&
        !saved &&
        (draft.createdBy.id === user.id ? (
          'من مسودة محفوظة. تُحذف المسودة عند حفظ الفاتورة.'
        ) : (
          <>
            من مسودة كتبها <bdi>{draft.createdBy.fullName}</bdi>. تُحذف المسودة عند حفظ الفاتورة.
          </>
        ))
      }
      action={<DraftsLink />}
    >
      {saved ? (
        <SavedMessage invoice={saved} />
      ) : (
        <InvoiceForm
          key={formNumber}
          customer={customer}
          draft={draft}
          onSaved={setSaved}
          onRestart={() => {
            // The invoice of this draft is saved, so an empty form is at another address
            if (draft) void navigate('/invoices/new', { state: FORCED })
            else setFormNumber(formNumber + 1)
          }}
        />
      )}
    </Page>
  )
}

function SavedMessage({ invoice }: { invoice: SavedInvoice }) {
  const canSeeDebtors = usePermission('CUSTOMERS:view')
  const box = useRef<HTMLDivElement>(null)

  // The button that saved is gone
  useEffect(() => box.current?.focus(), [])

  return (
    <div ref={box} tabIndex={-1} role="status" className="max-w-165 outline-none">
      <Card>
        <div className="flex flex-col items-start gap-4">
          <h2 className="text-[22px] text-ok">حُفظت الفاتورة {invoice.invoiceNo}</h2>
          <p className="text-lg wrap-anywhere">
            أُضيف <Money amount={invoice.debtAmount} className="font-bold" /> إلى دين{' '}
            <bdi>{invoice.customerName}</bdi>.
          </p>
          {invoice.receiptNo && (
            <p className="text-lg">
              حُفظت الدفعة الأولى بالإيصال <bdi dir="ltr">R-{invoice.receiptNo}</bdi>.
            </p>
          )}
          {canSeeDebtors && (
            <Link to="/" className={buttonClass('primary', 'hover:text-paper')}>
              قائمة المدينين
            </Link>
          )}
        </div>
      </Card>
    </div>
  )
}
