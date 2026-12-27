import { useEffect, useState } from 'react'
import { Link, useLocation } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { clocksDiffer, differenceNames, type Checks, type Difference } from '../checks.ts'
import { Alert } from '../components/Alert.tsx'
import { useCurrentUser } from '../session.ts'
import { formatMoment } from '../shop-date.ts'

const NOT_CHECKED =
  'لم يكتمل فحص الحسابات اليومي، فلا نعرف هل المبالغ متطابقة. يُعاد الفحص تلقائيًا. إذا بقي هذا التحذير فأخبر من يتابع النظام.'

type Answer = Checks & {
  /** The time of this device, when it is clearly not the time of the server. */
  deviceTime: string | null
}

/**
 * On every page of an ADMIN while the amounts disagree or a clock looks wrong. As for the backups,
 * asked with each page and not by a timer. It stops nothing.
 */
export function CheckWarning() {
  const admin = useCurrentUser().role === 'ADMIN'
  const { key } = useLocation()
  const [answer, setAnswer] = useState<Answer | 'failed' | null>(null)

  useEffect(() => {
    if (!admin) return
    const request = new AbortController()
    const sentAt = Date.now()
    api.get<Checks>('/api/checks', request.signal).then(
      (checks) => {
        const answeredAt = Date.now()
        const differs = clocksDiffer(checks.clock.now, sentAt, answeredAt)
        setAnswer({ ...checks, deviceTime: differs ? new Date(answeredAt).toISOString() : null })
      },
      (error: unknown) => {
        // Without a connection or a session the page itself says so
        if (error instanceof ApiError && error.status >= 500) setAnswer('failed')
      },
    )
    return () => request.abort()
  }, [admin, key])

  if (!admin || !answer) return null
  if (answer === 'failed') return <Alert tone="warn">{NOT_CHECKED}</Alert>
  const { books, clock, deviceTime } = answer
  return (
    <>
      {clock.behind && clock.lastOperationAt && (
        <Alert tone="warn" title="تأكد من ساعة جهاز المحل">
          الوقت عليه الآن {formatMoment(clock.now)}، وهذا قبل آخر عملية مسجلة (
          {formatMoment(clock.lastOperationAt)}). إما أن الساعة متأخرة الآن، أو كانت متقدمة وقت تلك
          العملية. صحّح التاريخ والوقت، ثم راجع تواريخ آخر الفواتير والدفعات.
        </Alert>
      )}
      {deviceTime && (
        <Alert tone="warn" title="ساعة جهاز المحل تختلف عن ساعة هذا الجهاز">
          بتوقيت عمّان: جهاز المحل {formatMoment(clock.now)}، وهذا الجهاز {formatMoment(deviceTime)}.
          إحدى الساعتين خطأ. تأكد من التاريخ والوقت على الجهازين.
        </Alert>
      )}
      {books.failed && <Alert tone="warn">{NOT_CHECKED}</Alert>}
      {books.differences.length > 0 && (
        <Alert tone="warn" title="فحص الحسابات اليومي وجد فرقًا في المبالغ">
          <ul className="flex flex-col gap-1">
            {books.differences.map((difference) => (
              <li key={difference.kind} className="wrap-anywhere">
                {differenceNames[difference.kind]}: <Found {...difference} />
              </li>
            ))}
          </ul>
          <p className="mt-2">
            راجع هذه العمليات. الفحص لا يغيّر شيئًا ولا يوقف البيع. آخر فحص:{' '}
            {formatMoment(books.checkedAt)}.
          </p>
        </Alert>
      )}
    </>
  )
}

function Found({ kind, count, first }: Difference) {
  // An invoice has its own page. A payment is reviewed in the account of its customer
  const ofInvoices = kind === 'INVOICE_ITEMS' || kind === 'INVOICE_OVERPAID'
  return (
    <>
      {first.map(({ id, number, customerId, customerName }, index) => (
        <span key={id}>
          {index > 0 && '، '}
          <Link
            to={ofInvoices ? `/invoices/${id}` : `/customers/${customerId}`}
            className="inline-flex min-h-11 items-center"
          >
            <bdi>{number === null ? customerName : ofInvoices ? number : `R-${number}`}</bdi>
          </Link>
        </span>
      ))}
      {count > first.length && `، وغيرها ${count - first.length}`}
    </>
  )
}
