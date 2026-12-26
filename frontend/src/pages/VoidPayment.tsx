import type { ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Money } from '../components/Money.tsx'
import { ErrorState, LoadingState } from '../components/states.tsx'
import { invoiceTitle, remainingWithout } from '../payment-rules.ts'
import { BalanceChange } from './BalanceChange.tsx'
import { ALREADY_VOIDED, usePayment, type Payment } from './use-payment.ts'
import { VoidDialog } from './VoidDialog.tsx'

type VoidPaymentProps = {
  id: number
  receiptNo: number
  onVoided: (payment: Payment) => void
  /** Someone else voided it meanwhile. */
  onOutdated: (error: ApiError) => void
  onClose: () => void
}

/** The question before voiding a payment (UC-08). All of it is voided, on all its invoices. */
export function VoidPayment({ id, receiptNo, onVoided, onOutdated, onClose }: VoidPaymentProps) {
  const { payment, failure, reload } = usePayment(id)
  const isActive = payment !== null && !payment.voided
  return (
    <VoidDialog<Payment>
      title={`إلغاء الإيصال R-${receiptNo}؟`}
      path={`/api/payments/${id}/void`}
      placeholder="مثال: خطأ في إدخال المبلغ"
      outdatedCodes={['PAYMENT_ALREADY_VOIDED']}
      ready={isActive}
      onVoided={onVoided}
      onOutdated={onOutdated}
      onClose={onClose}
    >
      {isActive ? (
        <>
          <p className="wrap-anywhere">
            يزيد دين <bdi>{payment.customerName}</bdi> بقيمة{' '}
            <Money amount={payment.amount} className="font-bold" />. تبقى الدفعة محفوظة كملغاة مع
            السبب، ولا يمكن التراجع عن الإلغاء.
          </p>
          {payment.customerBalance !== null && (
            <BalanceChange
              before={payment.customerBalance}
              after={remainingWithout(payment.amount, payment.customerBalance)}
              afterLabel="الرصيد بعد الإلغاء"
            />
          )}
          <div>
            <div className="text-sm text-muted">يعود المبلغ دينًا على</div>
            <ul>
              {payment.allocations.map((invoice) => (
                <li key={invoice.invoiceId}>
                  {invoiceTitle(invoice)}: <Money amount={invoice.amount} className="font-bold" />
                </li>
              ))}
            </ul>
          </div>
        </>
      ) : payment ? (
        <Alert tone="warn">{ALREADY_VOIDED}</Alert>
      ) : failure ? (
        <ErrorState message={failure.message} onRetry={reload} />
      ) : (
        <LoadingState />
      )}
    </VoidDialog>
  )
}
