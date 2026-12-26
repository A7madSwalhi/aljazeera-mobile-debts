import type { ApiError } from '../api/client.ts'
import { Money } from '../components/Money.tsx'
import type { Invoice } from './use-invoice.ts'
import { VoidDialog } from './VoidDialog.tsx'

type VoidInvoiceProps = {
  invoice: Pick<Invoice, 'id' | 'type' | 'customerName' | 'totalAmount'>
  /** With its number, such as "الفاتورة 1042". */
  name: string
  /** What the customer owes now, or null for a user who may not see it. */
  onVoided: (customerBalance: string | null) => void
  /** The invoice is not as the page shows it: paid or voided meanwhile. */
  onOutdated: (error: ApiError) => void
  onClose: () => void
}

/** The question before voiding an invoice or an old debt. */
export function VoidInvoice({ invoice, name, onVoided, onOutdated, onClose }: VoidInvoiceProps) {
  return (
    <VoidDialog<{ customerBalance: string | null }>
      title={`إلغاء ${name}؟`}
      path={`/api/invoices/${invoice.id}/void`}
      placeholder="مثال: خطأ في السعر"
      outdatedCodes={['INVOICE_HAS_PAYMENTS', 'INVOICE_ALREADY_VOIDED']}
      onVoided={({ customerBalance }) => onVoided(customerBalance)}
      onOutdated={onOutdated}
      onClose={onClose}
    >
      <p className="wrap-anywhere">
        ينقص دين <bdi>{invoice.customerName}</bdi> بقيمة{' '}
        <Money amount={invoice.totalAmount} className="font-bold" />.{' '}
        {invoice.type === 'OPENING_BALANCE' ? 'يبقى محفوظًا كملغى' : 'تبقى محفوظة كملغاة'} مع السبب،
        ولا يمكن التراجع عن الإلغاء.
      </p>
    </VoidDialog>
  )
}
