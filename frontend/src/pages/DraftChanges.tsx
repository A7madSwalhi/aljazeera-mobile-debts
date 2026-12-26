import { Alert } from '../components/Alert.tsx'
import { Money } from '../components/Money.tsx'
import type { OpenedDraft } from '../invoice-draft.ts'
import { formatDate } from '../shop-date.ts'

type DraftChangesProps = {
  draft: OpenedDraft
  /** The products that are still in the form. */
  productIds: number[]
  /** The customer in the form is still the stopped one. */
  isCustomerStopped: boolean
  /** The day of the draft, when the invoice will have another one. */
  writtenOn: string | null
  /** The price of a past day is not known, so nothing is compared (BR-18). */
  comparesPrices: boolean
  /** What this user may not do any more, so the form left it out. */
  lostPayment: boolean
  lostDate: boolean
}

/** BR-26: what is not as it was when the draft was saved. The server checks all of it again. */
export function DraftChanges({
  draft,
  productIds,
  isCustomerStopped,
  writtenOn,
  comparesPrices,
  lostPayment,
  lostDate,
}: DraftChangesProps) {
  const items = draft.items.filter(({ productId }) => productIds.includes(productId))
  const stopped = items.filter(({ active }) => !active)
  const repriced = comparesPrices
    ? items.filter(({ seenPrice, listPrice }) => seenPrice !== null && seenPrice !== listPrice)
    : []
  if (
    !isCustomerStopped &&
    !writtenOn &&
    !lostPayment &&
    !lostDate &&
    stopped.length + repriced.length === 0
  )
    return null

  return (
    <Alert tone="warn" title="راجع ما تغيّر منذ حفظ المسودة">
      <ul className="flex list-disc flex-col gap-1 ps-5 wrap-anywhere">
        {isCustomerStopped && (
          <li>
            الزبون <bdi>{draft.customer?.fullName}</bdi> موقوف الآن.
          </li>
        )}
        {stopped.map(({ productId, name }) => (
          <li key={productId}>
            السلعة <bdi>{name}</bdi> موقوفة الآن.
          </li>
        ))}
        {repriced.map(({ productId, name, seenPrice, listPrice }) => (
          <li key={productId}>
            تغيّر سعر <bdi>{name}</bdi> من <Money amount={seenPrice!} currency={false} /> إلى{' '}
            <Money amount={listPrice} />. سعر البيع بقي كما كُتب في المسودة.
          </li>
        ))}
        {writtenOn && (
          <li>كُتبت المسودة بتاريخ {formatDate(writtenOn)}، وتُسجل الفاتورة بتاريخ اليوم.</li>
        )}
        {lostPayment && <li>أُزيلت الدفعة الأولى، لأنك لا تملك صلاحية تسجيل الدفعات.</li>}
        {lostDate && (
          <li>التاريخ السابق لمن لديه صلاحية كاملة فقط، وتُسجل الفاتورة بتاريخ اليوم.</li>
        )}
      </ul>
    </Alert>
  )
}
