import { useEffect, useRef, useState } from 'react'
import { Link, useLocation } from 'react-router'
import { buttonClass } from '../components/button-class.ts'
import { Card } from '../components/Card.tsx'
import { Money } from '../components/Money.tsx'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
import { InvoiceForm, type SavedInvoice } from './InvoiceForm.tsx'

/** Selling on credit: the form, its review, and the number of the saved invoice. */
export function NewInvoicePage({ title }: { title: string }) {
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
    <Page title={title}>
      {saved ? (
        <SavedMessage invoice={saved} />
      ) : (
        <InvoiceForm
          key={formNumber}
          onSaved={setSaved}
          onRestart={() => setFormNumber(formNumber + 1)}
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
