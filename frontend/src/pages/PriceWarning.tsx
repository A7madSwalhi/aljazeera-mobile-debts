import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Money } from '../components/Money.tsx'
import { parseQuantity, priceDifference } from '../invoice-rules.ts'
import type { InvoiceLine } from './InvoiceLines.tsx'

type PriceWarningProps = {
  lines: InvoiceLine[]
  /** Why the server asked, when a price changed after the page showed it. */
  reason?: string
  onRestore: () => void
}

/** The question of BR-18 in the review: what is sold for another price than its own. */
export function PriceWarning({ lines, reason, onRestore }: PriceWarningProps) {
  return (
    <Alert tone="warn">
      <div className="flex flex-col items-start gap-2.5">
        {reason && <p>{reason}</p>}
        <strong className="text-lg">متأكد أنك لا تريد البيع بالسعر الأصلي؟</strong>
        {lines.map((line) => (
          <Difference key={line.id} line={line} />
        ))}
        <Button variant="secondary" onClick={onRestore}>
          إرجاع السعر الأصلي
        </Button>
      </div>
    </Alert>
  )
}

function Difference({ line }: { line: InvoiceLine }) {
  const difference = priceDifference(line)
  if (!difference) return null
  const { isDiscount, unitPrice, perPiece, total } = difference
  return (
    <p className="wrap-anywhere">
      <bdi>{line.name}</bdi>: الأصلي <Money amount={line.listPrice} currency={false} />، وسعر البيع{' '}
      <Money amount={unitPrice} currency={false} />.{' '}
      <strong>
        {isDiscount ? 'خصم' : 'زيادة'} <Money amount={perPiece} /> للقطعة
        {/* For one piece it is the same amount */}
        {parseQuantity(line.quantity) !== 1n && (
          <>
            ، {isDiscount ? 'ومجموعه' : 'ومجموعها'} <Money amount={total} />
          </>
        )}
      </strong>
    </p>
  )
}
