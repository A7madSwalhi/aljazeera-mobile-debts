import type { ReactNode } from 'react'
import { Alert } from '../components/Alert.tsx'
import { ConfirmStep } from '../components/ConfirmStep.tsx'
import { Money } from '../components/Money.tsx'
import { methodNames, type PaymentMethod } from '../payment-methods.ts'
import { invoiceTitle, minutesAgo, type PaymentPreview } from '../payment-rules.ts'
import { formatDate } from '../shop-date.ts'
import { BalanceChange } from './BalanceChange.tsx'

type PaymentReviewProps = {
  preview: PaymentPreview
  method: PaymentMethod
  /** Why the server asks again, when something changed after the first review. */
  notice?: string
  /** The wrong payment that this one replaces. */
  correcting?: { receiptNo: number; amount: string }
  onConfirm: () => Promise<void>
  onBack: () => void
  /** The failure of the save. */
  children: ReactNode
}

export function PaymentReview({
  preview: {
    customerName,
    amount,
    paidAt,
    balanceBefore,
    balanceAfter,
    allocations,
    similarPayment,
  },
  method,
  notice,
  correcting,
  onConfirm,
  onBack,
  children,
}: PaymentReviewProps) {
  return (
    <ConfirmStep
      title="تأكد من المبلغ قبل الحفظ"
      confirmLabel={correcting ? 'تأكيد التصحيح' : 'حفظ الدفعة'}
      backLabel="تعديل المبلغ"
      onConfirm={onConfirm}
      onBack={onBack}
    >
      {notice && <Alert tone="warn">{notice}</Alert>}
      {/* The page shows it beside its title, which the focus has just passed */}
      <p className="sr-only">الزبون {customerName}</p>
      {correcting && (
        <p>
          يُلغى الإيصال <bdi dir="ltr">R-{correcting.receiptNo}</bdi> بقيمة{' '}
          <Money amount={correcting.amount} className="font-bold" />، ويُسجل بدله:
        </p>
      )}
      <p className="flex flex-wrap items-baseline gap-x-2">
        <Money
          amount={amount}
          currency={false}
          className="text-[36px] leading-tight font-bold tablet:text-[48px]"
        />{' '}
        <span className="text-xl font-medium text-muted tabular-nums">
          د.أ، {methodNames[method]}، {formatDate(paidAt)}
        </span>
      </p>
      <BalanceChange
        before={balanceBefore}
        after={balanceAfter}
        afterLabel={correcting ? 'الرصيد بعد التصحيح' : 'الرصيد بعد الحفظ'}
      />
      <div>
        <div className="text-sm text-muted">تُحسب على</div>
        {allocations ? (
          <ul className="text-lg">
            {allocations.map((invoice) => (
              <li key={invoice.invoiceId}>
                {invoiceTitle(invoice)}: <Money amount={invoice.amount} className="font-bold" />
              </li>
            ))}
          </ul>
        ) : (
          <p className="text-lg">{correcting ? 'فواتير الزبون' : 'الأقدم أولًا'}</p>
        )}
      </div>
      {similarPayment && (
        <Alert tone="warn">
          <strong>انتبه:</strong> سُجلت دفعة <Money amount={amount} /> لنفس الزبون{' '}
          {minutesAgo(similarPayment.minutesAgo)} (<bdi dir="ltr">R-{similarPayment.receiptNo}</bdi>
          ). احفظ فقط إذا كانت هذه دفعة ثانية.
        </Alert>
      )}
      {children}
    </ConfirmStep>
  )
}
