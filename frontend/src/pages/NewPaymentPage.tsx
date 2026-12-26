import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Button } from '../components/Button.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Card } from '../components/Card.tsx'
import { Money } from '../components/Money.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
import { CustomerPicker } from './CustomerPicker.tsx'
import { PaymentForm, type PayingCustomer, type SavedPayment } from './PaymentForm.tsx'

const PATH = '/payments/new'
const TITLE = 'تسجيل دفعة'

/**
 * Taking a payment (UC-06). The customer is in the address, and so is the invoice that the page was
 * opened from: /payments/new?customer=5&invoice=12
 */
export function NewPaymentPage() {
  const [parameters] = useSearchParams()
  const id = parameters.get('customer') ?? ''
  // Any longer number is not one of ours, and does not fit in the server
  if (!/^[1-9]\d{0,17}$/.test(id)) return <ChooseCustomer />
  const invoiceId = parameters.get('invoice')
  return <PaymentOf key={`${id}-${invoiceId}`} id={id} invoiceId={invoiceId} />
}

function ChooseCustomer() {
  const navigate = useNavigate()
  return (
    <div className={column}>
      <Page title={TITLE}>
        <Card>
          <CustomerPicker
            owing
            hint="يظهر من عليه دين فقط."
            value={null}
            onChange={(customer) => customer && void navigate(`${PATH}?customer=${customer.id}`)}
          />
        </Card>
      </Page>
    </div>
  )
}

function PaymentOf({ id, invoiceId }: { id: string; invoiceId: string | null }) {
  const { customer, failure, reload, clear } = usePayingCustomer(id)
  const canSeeCustomers = usePermission('CUSTOMERS:view')
  const [saved, setSaved] = useState<SavedPayment | null>(null)

  /** With what remains now. The form that opens after it has another request key. */
  function restart() {
    setSaved(null)
    clear()
    reload()
  }

  return (
    <div className={column}>
      <Page
        title={TITLE}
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
        action={
          customer && (
            <p className="min-w-0 text-lg wrap-anywhere">
              <bdi>{customer.fullName}</bdi>، المتبقي{' '}
              <Money amount={saved?.customerBalance ?? customer.remaining} className="font-bold" />
            </p>
          )
        }
      >
        {!customer ? (
          <Card>
            {!failure ? (
              <LoadingState />
            ) : failure.status === 404 ? (
              <EmptyState message={failure.message} action={anotherCustomer} />
            ) : (
              <ErrorState message={failure.message} onRetry={reload} />
            )}
          </Card>
        ) : saved ? (
          <SavedMessage name={customer.fullName} payment={saved} onAnother={restart} />
        ) : /[1-9]/.test(customer.remaining) ? (
          <PaymentForm
            customer={customer}
            invoiceId={invoiceId}
            onSaved={setSaved}
            onOutdated={reload}
            onRestart={restart}
          />
        ) : (
          <Card>
            <EmptyState message="لا يوجد دين على هذا الزبون." action={anotherCustomer} />
          </Card>
        )}
      </Page>
    </div>
  )
}

function usePayingCustomer(id: string) {
  const [customer, setCustomer] = useState<PayingCustomer | null>(null)
  const [failure, setFailure] = useState<{ status: number; message: string } | null>(null)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api
      .get<PayingCustomer>(`/api/payments/customers/${id}`, request.signal)
      .then(setCustomer, (error: unknown) => {
        if (request.signal.aborted) return
        setFailure(
          error instanceof ApiError
            ? { status: error.status, message: error.message }
            : { status: 0, message: String(error) },
        )
      })
    return () => request.abort()
  }, [id, attempt])

  return {
    customer,
    failure,
    clear: () => setCustomer(null),
    /** What is shown stays until the answer. */
    reload() {
      setFailure(null)
      setAttempt((current) => current + 1)
    },
  }
}

type SavedMessageProps = { name: string; payment: SavedPayment; onAnother: () => void }

function SavedMessage({ name, payment, onAnother }: SavedMessageProps) {
  const canSeeDebtors = usePermission('CUSTOMERS:view')
  const box = useRef<HTMLDivElement>(null)

  // The button that saved is gone
  useEffect(() => box.current?.focus(), [])

  return (
    <div ref={box} tabIndex={-1} role="status" className="outline-none">
      <Card>
        <div className="flex flex-col gap-4">
          <h2 className="text-[22px] text-ok">
            حُفظت الدفعة، إيصال <bdi dir="ltr">R-{payment.receiptNo}</bdi>
          </h2>
          <p className="text-lg wrap-anywhere">
            دفع <bdi>{name}</bdi> <Money amount={payment.amount} className="font-bold" />، والمتبقي
            عليه <Money amount={payment.customerBalance} className="font-bold" />.
          </p>
          <div className="flex flex-wrap gap-3">
            {canSeeDebtors && (
              <Link to="/" className={buttonClass('primary', 'hover:text-paper')}>
                قائمة المدينين
              </Link>
            )}
            <Button variant="secondary" onClick={onAnother}>
              تسجيل دفعة أخرى
            </Button>
          </div>
        </div>
      </Card>
    </div>
  )
}

/** As wide as the design, in the middle of the page. */
const column = 'mx-auto flex w-full max-w-168 flex-col gap-5'

const anotherCustomer = (
  <Link to={PATH} className={buttonClass('secondary')}>
    اختيار زبون آخر
  </Link>
)
