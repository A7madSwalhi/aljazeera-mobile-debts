import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { Alert } from '../components/Alert.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Card } from '../components/Card.tsx'
import { Money } from '../components/Money.tsx'
import { ErrorState, LoadingState } from '../components/states.tsx'
import { isId } from '../ids.ts'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
import { todayInShop } from '../shop-date.ts'
import { InvoiceForm, type SavedInvoice } from './InvoiceForm.tsx'
import { NotFoundPage } from './NotFoundPage.tsx'
import { hasPayments, useInvoice, type Invoice } from './use-invoice.ts'

/** The form of a new invoice, filled with the wrong one that it replaces (UC-09). */
export function CorrectInvoicePage() {
  const { id = '' } = useParams()
  if (!isId(id)) return <NotFoundPage />
  return <Correction key={id} id={id} />
}

function Correction({ id }: { id: string }) {
  const { invoice, failure, reload } = useInvoice(id)
  const isAdmin = usePermission('ADMIN')
  const navigate = useNavigate()
  const [saved, setSaved] = useState<SavedInvoice | null>(null)

  if (!invoice) {
    return (
      <Page title="تصحيح فاتورة">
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

  const problem = whyNot(invoice, isAdmin)
  return (
    <Page
      title={`تصحيح الفاتورة ${invoice.invoiceNo}`}
      back={
        !saved && (
          <Link
            to={`/invoices/${id}`}
            className="-my-2 inline-flex min-h-11 items-center self-start font-medium"
          >
            العودة إلى الفاتورة
          </Link>
        )
      }
      subtitle="تُلغى الفاتورة القديمة وتُسجل البديلة معًا. تبقى الاثنتان ظاهرتين ومرتبطتين."
    >
      {saved ? (
        <SavedMessage wrong={invoice} right={saved} />
      ) : problem ? (
        <Alert tone="warn">{problem}</Alert>
      ) : (
        <InvoiceForm
          correcting={{
            ...invoice,
            customer: { id: invoice.customerId, fullName: invoice.customerName, phone: '' },
            dueDate: invoice.dueDate ?? '',
            lines: invoice.items.map((item) => ({
              id: item.productId,
              name: item.description,
              quantity: String(item.quantity),
              unitPrice: item.unitPrice,
              listPrice: item.listPrice ?? item.unitPrice,
            })),
          }}
          onSaved={setSaved}
          onRestart={() => void navigate(`/invoices/${id}`)}
        />
      )}
    </Page>
  )
}

/** The server checks all of it again. */
function whyNot({ type, status, invoiceDate, items }: Invoice, isAdmin: boolean) {
  if (status === 'VOIDED') return 'هذه الفاتورة ملغاة سابقًا.'
  if (type === 'OPENING_BALANCE') return 'الدين القديم لا يُصحح. ألغِه ثم أضفه من جديد.'
  if (status !== 'UNPAID') return hasPayments('تصحيح')
  if (invoiceDate < todayInShop() && !isAdmin)
    return 'تصحيح فاتورة بتاريخ سابق لمن لديه صلاحية كاملة فقط.'
  // The form has one line for a product, and never saves two
  if (new Set(items.map((item) => item.productId)).size < items.length)
    return 'في الفاتورة سطران للسلعة نفسها، ولا تُصحح من هنا. ألغِها ثم سجّل فاتورة جديدة.'
}

function SavedMessage({ wrong, right }: { wrong: Invoice; right: SavedInvoice }) {
  const box = useRef<HTMLDivElement>(null)

  // The button that saved is gone
  useEffect(() => box.current?.focus(), [])

  return (
    <div ref={box} tabIndex={-1} role="status" className="max-w-165 outline-none">
      <Card>
        <div className="flex flex-col items-start gap-4">
          <h2 className="text-[22px] text-ok">تم التصحيح</h2>
          <p className="text-lg wrap-anywhere">
            أُلغيت الفاتورة {wrong.invoiceNo} وسُجلت بدلها الفاتورة {right.invoiceNo} للزبون{' '}
            <bdi>{right.customerName}</bdi> بقيمة{' '}
            <Money amount={right.totalAmount} className="font-bold" />.
          </p>
          {/* BR-07 */}
          <p className="text-muted">إذا ألغيت دفعات قبل التصحيح، سجّلها من جديد.</p>
          <Link to={`/invoices/${right.id}`} className={buttonClass('primary', 'hover:text-paper')}>
            فتح الفاتورة {right.invoiceNo}
          </Link>
        </div>
      </Card>
    </div>
  )
}
