import type { ReactNode } from 'react'
import { Alert } from '../components/Alert.tsx'
import { ConfirmStep } from '../components/ConfirmStep.tsx'
import { Money } from '../components/Money.tsx'
import { methodNames, type PaymentMethod } from '../payment-methods.ts'
import { invoiceTitle, minutesAgo, type PaymentPreview } from '../payment-rules.ts'
import { formatDate } from '../shop-date.ts'

type PaymentReviewProps = {
  preview: PaymentPreview
  method: PaymentMethod
  /** Why the server asks again, when something changed after the first review. */
  notice?: string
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
  onConfirm,
  onBack,
  children,
}: PaymentReviewProps) {
  return (
    <ConfirmStep
      title="تأكد من المبلغ قبل الحفظ"
      confirmLabel="حفظ الدفعة"
      backLabel="تعديل المبلغ"
      onConfirm={onConfirm}
      onBack={onBack}
    >
      {notice && <Alert tone="warn">{notice}</Alert>}
      {/* The page shows it beside its title, which the focus has just passed */}
      <p className="sr-only">الزبون {customerName}</p>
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
      <dl className="flex flex-wrap gap-3">
        <Balance label="الرصيد الآن" amount={balanceBefore} />
        <Balance label="الرصيد بعد الحفظ" amount={balanceAfter} />
      </dl>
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
          <p className="text-lg">الأقدم أولًا</p>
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

/** Beside each other, or below each other when the amounts are long. */
function Balance({ label, amount }: { label: string; amount: string }) {
  return (
    <div className="flex-[1_1_calc(50%-6px)]">
      <dt className="text-sm text-muted">{label}</dt>
      <dd>
        <Money amount={amount} className="text-2xl font-semibold" />
      </dd>
    </div>
  )
}
