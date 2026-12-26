import type { ReactNode } from 'react'
import type { ApiError } from '../api/client.ts'
import { rowButton } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Money } from '../components/Money.tsx'
import { ReceiptNo } from '../components/MovementLine.tsx'
import { usePermission } from '../permissions.ts'
import { todayInShop } from '../shop-date.ts'
import { CorrectPayment } from './CorrectPayment.tsx'
import { PdfDownload } from './PdfDownload.tsx'
import type { Payment } from './use-payment.ts'
import { VoidPayment } from './VoidPayment.tsx'

type Receipt = { id: number; receiptNo: number; paidAt: string }

/** What the user started on one payment of a list. */
export type PaymentChange = {
  kind: 'void' | 'correct'
  payment: Receipt
  /** The button, which takes the focus back. */
  opener: HTMLElement
}

export type Notice = { tone: 'ok' | 'warn'; text: ReactNode }

type PaymentButtonsProps = { payment: Receipt; onStart: (change: PaymentChange) => void }

/** For a payment that counts. Whoever sees it may print it, and changing it has its own permission. */
export function PaymentButtons({ payment, onStart }: PaymentButtonsProps) {
  const canEdit = usePermission('PAYMENTS:edit')
  const isAdmin = usePermission('ADMIN')
  // For screen readers, which read the button without its row
  const name = <span className="sr-only">الإيصال R-{payment.receiptNo}</span>
  const button = (kind: PaymentChange['kind'], word: string) => (
    <Button
      variant="secondary"
      className={rowButton}
      onClick={({ currentTarget }) => onStart({ kind, payment, opener: currentTarget })}
    >
      {word} {name}
    </Button>
  )
  return (
    <div className="flex flex-wrap items-start gap-2">
      {/* The replacement keeps the day, and a past day is for an ADMIN only (BR-17) */}
      {canEdit && (isAdmin || payment.paidAt >= todayInShop()) && button('correct', 'تصحيح')}
      {canEdit && button('void', 'إلغاء')}
      <PdfDownload
        path={`/api/payments/${payment.id}/pdf`}
        variant="secondary"
        className={rowButton}
      >
        تنزيل PDF <span className="sr-only">للإيصال R-{payment.receiptNo}</span>
      </PdfDownload>
    </div>
  )
}

type PaymentChangeStepProps = {
  change: PaymentChange
  /** It is done, or someone else did it meanwhile. The page is not what it was. */
  onDone: (notice: Notice) => void
  onClose: () => void
}

/** The dialog that voids the payment, or the form that corrects it (UC-08), below the list. */
export function PaymentChangeStep({ change, onDone, onClose }: PaymentChangeStepProps) {
  const { id, receiptNo } = change.payment
  const shared = {
    id,
    receiptNo,
    onOutdated: (error: ApiError) => onDone({ tone: 'warn', text: error.message }),
    onClose,
  }
  if (change.kind === 'void')
    return (
      <VoidPayment
        {...shared}
        onVoided={(payment) =>
          onDone({
            tone: 'ok',
            text: (
              <>
                أُلغي الإيصال <ReceiptNo number={payment.receiptNo} />.{' '}
                <BalanceNow payment={payment} />
              </>
            ),
          })
        }
      />
    )
  return (
    <CorrectPayment
      key={id}
      {...shared}
      onCorrected={(right) =>
        onDone({
          tone: 'ok',
          text: (
            <>
              تم التصحيح. أُلغي الإيصال <ReceiptNo number={receiptNo} /> وسُجل بدله{' '}
              <ReceiptNo number={right.receiptNo} /> بقيمة <Money amount={right.amount} />.{' '}
              <BalanceNow payment={right} />
            </>
          ),
        })
      }
    />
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
