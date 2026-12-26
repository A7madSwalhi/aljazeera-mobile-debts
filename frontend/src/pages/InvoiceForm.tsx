import { useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { Link } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { ConfirmStep } from '../components/ConfirmStep.tsx'
import { toAmountText } from '../components/digits.ts'
import { Field } from '../components/Field.tsx'
import { Money } from '../components/Money.tsx'
import { PaymentMethods } from '../components/PaymentMethods.tsx'
import { forgetCopy, isEmptyDraft, type DraftContent, type OpenedDraft } from '../invoice-draft.ts'
import {
  checkDueDate,
  checkFirstPayment,
  checkInvoiceDate,
  checkQuantity,
  checkTotal,
  checkUnitPrice,
  debtAmount,
  firstPaymentAmount,
  invoiceTotal,
  parseQuantity,
  priceDifference,
} from '../invoice-rules.ts'
import { methodNames, type PaymentMethod } from '../payment-methods.ts'
import { usePermission } from '../permissions.ts'
import { newRequestKey } from '../request-key.ts'
import { dayInShop, formatDate, todayInShop } from '../shop-date.ts'
import { checkReason, cleanReason } from '../void-reason.ts'
import { CustomerForm } from './CustomerForm.tsx'
import { CustomerPicker, type CustomerChoice } from './CustomerPicker.tsx'
import { DraftChanges } from './DraftChanges.tsx'
import { InvoiceLines, type InvoiceLine, type LineErrors } from './InvoiceLines.tsx'
import { PriceWarning } from './PriceWarning.tsx'
import { ProductPicker, type ProductChoice } from './ProductPicker.tsx'
import { useLeaveQuestion } from './use-leave-question.tsx'

/** The answer of POST /api/invoices, with the name of the customer. */
export type SavedInvoice = {
  id: number
  invoiceNo: number
  /** Text, such as "212.100". */
  totalAmount: string
  /** The total without the first payment. */
  debtAmount: string
  /** Of the first payment, or null without one. */
  receiptNo: number | null
  customerName: string
}

/** Named as in the request. */
type Errors = {
  customerId?: string
  reason?: string
  items?: string
  firstPayment?: string
  invoiceDate?: string
  dueDate?: string
  /** By the id of the product, which stays the same when another line is removed. */
  lines: Record<number, LineErrors>
}

type Answer = Omit<SavedInvoice, 'customerName'>

/** The warning of the server, and the answer to it. */
const PRICE_DIFFERS = 'PRICE_DIFFERS'
type CurrentPrice = { productId: number; listPrice: string }

/** As the server says it to an ADMIN. */
const STOPPED_TODAY = 'هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا'
/** And to the others, who meet him only in a draft. */
const STOPPED = 'هذا الزبون موقوف. فعّله أو اختر زبونًا آخر'
const STOPPED_PRODUCT = 'هذه السلعة موقوفة. أزلها من الفاتورة'

const NO_ERRORS: Errors = { lines: {} }

/** A wrong invoice, to fill the form with. It is voided when this form is saved. */
export type WrongInvoice = {
  id: number
  invoiceNo: number
  totalAmount: string
  customer: CustomerChoice
  /** The replacement keeps it. */
  invoiceDate: string
  dueDate: string
  lines: InvoiceLine[]
}

type InvoiceFormProps = {
  /** Undefined for a new invoice. */
  correcting?: WrongInvoice
  /** What was typed before, to go on with. It is gone when this form is saved (BR-26). */
  draft?: OpenedDraft
  /** Already chosen, and may still be changed. */
  customer?: CustomerChoice
  onSaved: (invoice: SavedInvoice) => void
  /** Leaves this form, whose request key was used, for an empty one or for the wrong invoice. */
  onRestart: () => void
}

/** Everything typed stays here until the server answers that the invoice is saved. */
export function InvoiceForm({
  correcting,
  draft,
  customer: chosen,
  onSaved,
  onRestart,
}: InvoiceFormProps) {
  /** BR-17. A correction keeps the date of the wrong invoice. */
  const canChooseDate = usePermission('ADMIN') && !correcting
  const canAddCustomer = usePermission('CUSTOMERS:create')
  // The search for a product is for whoever may add an invoice
  const canAddProduct = usePermission('INVOICES:create')
  // After a correction the payments are recorded again on their own (BR-07)
  const canAddPayment = usePermission('PAYMENTS:create') && !correcting
  const canSeeProducts = usePermission('PRODUCTS:view')
  const form = useRef<HTMLDivElement>(null)
  const customerBox = useRef<HTMLDivElement>(null)
  const productBox = useRef<HTMLDivElement>(null)
  const dueDateBox = useRef<HTMLDivElement>(null)
  const reviewBox = useRef<HTMLDivElement>(null)
  const newCustomerButton = useRef<HTMLButtonElement>(null)
  const reviewButton = useRef<HTMLButtonElement>(null)
  // One for the life of the form, also after an edit: an answer that was lost may have been a save
  // Also for its draft, so that two tabs with the same draft never save two invoices
  const [requestKey] = useState(() => draft?.requestKey ?? newRequestKey())
  const [customer, setCustomer] = useState<CustomerChoice | null>(
    correcting?.customer ?? draft?.customer ?? chosen ?? null,
  )
  const [lines, setLines] = useState<InvoiceLine[]>(
    () =>
      correcting?.lines ??
      draft?.items.map(({ productId, ...line }) => ({ id: productId, ...line })) ??
      [],
  )
  const [dueDate, setDueDate] = useState(correcting?.dueDate ?? draft?.dueDate ?? '')
  const [reason, setReason] = useState('')
  // The permission may be gone since the draft was saved
  const [firstPayment, setFirstPayment] = useState(
    (canAddPayment && draft?.firstPayment?.amount) || '',
  )
  const [method, setMethod] = useState<PaymentMethod>(draft?.firstPayment?.method ?? 'CASH')
  /** Null for today, also when midnight passes while the form is open. */
  const [chosenDate, setChosenDate] = useState<string | null>(
    (canChooseDate && draft?.invoiceDate) || null,
  )
  const [errors, setErrors] = useState<Errors>(() => ({ lines: stoppedProducts(lines) }))
  const [isAddingCustomer, setAddingCustomer] = useState(false)
  const [notice, setNotice] = useState('')
  const [isReviewing, setReviewing] = useState(false)
  const [failure, setFailure] = useState<ApiError | null>(null)

  const today = todayInShop()
  const date = correcting?.invoiceDate ?? chosenDate ?? today
  const isPast = date !== '' && date < today
  const customerError =
    errors.customerId ??
    (customer?.active === false && date === today
      ? canChooseDate
        ? STOPPED_TODAY
        : STOPPED
      : undefined)
  const total = invoiceTotal(lines)
  // The price of a past day is not known, so there is nothing to compare with
  const hasOtherPrices = !isPast && lines.some(priceDifference)
  const debt = debtAmount(firstPayment, lines)
  /** Null when the customer pays nothing now. */
  const paid = firstPaymentAmount(firstPayment)

  // ---- the draft

  const content: DraftContent = {
    customerId: customer?.id ?? null,
    invoiceDate: chosenDate,
    dueDate: dueDate || null,
    firstPayment: firstPayment.trim() ? { amount: firstPayment, method } : null,
    items: lines.map(({ id, quantity, unitPrice, listPrice }) => ({
      productId: id,
      quantity,
      unitPrice,
      listPrice,
    })),
  }
  const [opened] = useState(() => JSON.stringify(content))
  // A correction would lose the invoice that it voids, so it has no draft
  const isUnsaved = !correcting && !isEmptyDraft(content) && JSON.stringify(content) !== opened
  const leaveQuestion = useLeaveQuestion(
    { ...content, requestKey, version: draft?.version ?? null },
    isUnsaved,
  )

  function focusField(box: React.RefObject<HTMLElement | null>) {
    box.current?.querySelector('input')?.focus()
  }

  // ---- the customer

  function chooseCustomer(chosen: CustomerChoice | null) {
    setCustomer(chosen)
    setErrors((current) => ({ ...current, customerId: undefined }))
  }

  function closeCustomerForm() {
    flushSync(() => {
      setAddingCustomer(false)
      setNotice('')
    })
    newCustomerButton.current?.focus()
  }

  function customerAdded(added: CustomerChoice) {
    flushSync(() => {
      chooseCustomer(added)
      setAddingCustomer(false)
      setNotice('')
    })
    focusField(customerBox)
  }

  function chooseDate(chosen: string) {
    setChosenDate(chosen === today ? null : chosen)
    // They depend on the date
    setErrors((current) => ({
      ...current,
      customerId: undefined,
      invoiceDate: undefined,
      dueDate: undefined,
    }))
  }

  // ---- the lines

  function addProduct({ id, name, defaultPrice }: ProductChoice) {
    setLines((current) => {
      if (!current.some((line) => line.id === id))
        return [
          ...current,
          { id, name, quantity: '1', unitPrice: defaultPrice, listPrice: defaultPrice },
        ]
      // The same barcode again means one more piece
      return current.map((line) =>
        line.id === id
          ? {
              ...line,
              quantity: String((parseQuantity(line.quantity) ?? 0n) + 1n),
              // It may have changed since the first one
              listPrice: defaultPrice,
            }
          : line,
      )
    })
    clearLineErrors(id, 'productId', 'quantity')
  }

  function editLine(id: number, change: Partial<Pick<InvoiceLine, 'quantity' | 'unitPrice'>>) {
    setLines((current) => current.map((line) => (line.id === id ? { ...line, ...change } : line)))
    clearLineErrors(id, ...(Object.keys(change) as (keyof typeof change)[]))
  }

  function removeLine(id: number) {
    flushSync(() => {
      setLines((current) => current.filter((line) => line.id !== id))
      clearLineErrors(id, 'productId', 'quantity', 'unitPrice')
    })
    // The button is gone with its line
    if (productBox.current) focusField(productBox)
    else reviewButton.current?.focus()
  }

  /** Also the messages that depend on the total. */
  function clearLineErrors(id: number, ...names: (keyof LineErrors)[]) {
    setErrors((current) => ({
      ...current,
      items: undefined,
      firstPayment: undefined,
      lines: {
        ...current.lines,
        [id]: { ...current.lines[id], ...Object.fromEntries(names.map((n) => [n, undefined])) },
      },
    }))
  }

  // ---- the review and the save

  function showErrors(found: Errors) {
    flushSync(() => {
      setReviewing(false)
      setErrors(found)
    })
    form.current?.querySelector<HTMLElement>('[aria-invalid], [data-problem]')?.focus()
  }

  function review() {
    if (isAddingCustomer) {
      setNotice('احفظ الزبون الجديد أو اضغط "رجوع" في نموذجه أولًا.')
      return
    }
    const found: Errors = {
      customerId: customer ? customerError : 'اختر الزبون',
      reason: correcting && checkReason(reason),
      invoiceDate: correcting ? undefined : checkInvoiceDate(date, today),
      items: lines.length === 0 ? 'أضف سلعة واحدة على الأقل' : checkTotal(lines),
      firstPayment: checkFirstPayment(firstPayment, lines),
      dueDate: checkTypedDueDate(),
      lines: Object.fromEntries(
        lines.map(({ id, quantity, unitPrice, active }) => [
          id,
          {
            productId: active === false ? STOPPED_PRODUCT : undefined,
            quantity: checkQuantity(quantity),
            unitPrice: checkUnitPrice(unitPrice),
          },
        ]),
      ),
    }
    if (hasErrors(found)) showErrors(found)
    else {
      setErrors(NO_ERRORS)
      setFailure(null)
      setReviewing(true)
    }
  }

  function checkTypedDueDate() {
    // A half-typed date reads as empty, and would be saved as no date at all
    const input = dueDateBox.current?.querySelector('input')
    if (input?.validity.badInput) return 'أكمل تاريخ الاستحقاق أو امسحه'
    return checkDueDate(dueDate, date)
  }

  function backToForm() {
    flushSync(() => setReviewing(false))
    reviewButton.current?.focus()
  }

  function restorePrices() {
    const restored = lines.map((line) => ({ ...line, unitPrice: line.listPrice }))
    // Another total may be too large, or not more than the first payment
    const found: Errors = {
      items: checkTotal(restored),
      firstPayment: checkFirstPayment(firstPayment, restored),
      lines: {},
    }
    flushSync(() => {
      setLines(restored)
      setFailure(null)
    })
    if (hasErrors(found)) showErrors(found)
    // The button is gone with the warning, and the total is another one
    else reviewBox.current?.querySelector<HTMLElement>('[role=group]')?.focus()
  }

  /** A price changed after the page showed it: ask about the new one, and save nothing yet. */
  function showCurrentPrices(prices: CurrentPrice[]) {
    const current = new Map(prices.map(({ productId, listPrice }) => [productId, listPrice]))
    setLines((shown) =>
      shown.map((line) => ({ ...line, listPrice: current.get(line.id) ?? line.listPrice })),
    )
  }

  async function save(buyer: CustomerChoice) {
    setFailure(null)
    try {
      const invoice = {
        requestKey,
        customerId: buyer.id,
        // The server knows today better, and the date of a wrong invoice
        invoiceDate: isPast && !correcting ? date : null,
        dueDate: dueDate || null,
        firstPayment: paid && { amount: paid, method },
        // Only for the original prices of these lines, which are the ones on the screen
        confirmed: hasOtherPrices ? [PRICE_DIFFERS] : [],
        items: lines.map(({ id, quantity, unitPrice, listPrice }) => ({
          productId: id,
          quantity: Number(parseQuantity(quantity)),
          unitPrice: toAmountText(unitPrice),
          listPrice,
        })),
      }
      const answer = await (correcting
        ? api.post<Answer>(`/api/invoices/${correcting.id}/correct`, {
            reason: cleanReason(reason),
            replacement: invoice,
          })
        : api.post<Answer>('/api/invoices', invoice))
      forgetCopy(requestKey)
      onSaved({ ...answer, customerName: buyer.fullName })
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.warning === PRICE_DIFFERS) showCurrentPrices(error.data.prices as CurrentPrice[])
      const found = fromServer(error.errors, lines)
      if (hasErrors(found)) showErrors(found)
      else setFailure(error)
    }
  }

  const isPriceQuestion = hasOtherPrices && failure?.warning === PRICE_DIFFERS

  if (isReviewing && customer && total && debt) {
    return (
      <div ref={reviewBox} className="max-w-165">
        {leaveQuestion}
        <ConfirmStep
          title={correcting ? 'تأكد من التصحيح قبل الحفظ' : 'تأكد من الفاتورة قبل الحفظ'}
          confirmLabel={
            hasOtherPrices ? 'نعم، احفظ بهذا السعر' : correcting ? 'تأكيد التصحيح' : 'حفظ الفاتورة'
          }
          backLabel="تعديل"
          onConfirm={() => save(customer)}
          onBack={backToForm}
        >
          {correcting && (
            <p className="text-lg wrap-anywhere">
              تُلغى الفاتورة {correcting.invoiceNo} ومجموعها{' '}
              <Money amount={correcting.totalAmount} className="font-bold" />، وتُسجل بدلها هذه
              الفاتورة. السبب: {cleanReason(reason)}
            </p>
          )}
          <p className="text-lg wrap-anywhere">
            <bdi>{customer.fullName}</bdi>، بتاريخ {formatDate(date)}، مجموع الفاتورة{' '}
            <Money amount={total} className="font-bold" />
            {canAddPayment && '، والدفعة الأولى '}
            {canAddPayment && !paid && 'لا يوجد'}
            {paid && (
              <>
                <Money amount={paid} className="font-bold" /> {methodNames[method]}
              </>
            )}
            {dueDate && `، وتاريخ الاستحقاق ${formatDate(dueDate)}`}.
          </p>
          <Debt amount={debt} className="text-[36px] tablet:text-[48px]" />
          {hasOtherPrices && (
            <PriceWarning
              lines={lines}
              reason={isPriceQuestion ? failure?.message : undefined}
              onRestore={restorePrices}
            />
          )}
          {failure && !isPriceQuestion && (
            <SaveFailure
              error={failure}
              restartLabel={correcting ? 'فتح الفاتورة' : 'بدء فاتورة جديدة'}
              onRestart={() => {
                forgetCopy(requestKey)
                onRestart()
              }}
            />
          )}
        </ConfirmStep>
      </div>
    )
  }

  return (
    <div ref={form} className="flex flex-wrap items-start gap-5 tablet:gap-7">
      {leaveQuestion}
      {draft && (
        <div className="basis-full empty:hidden">
          <DraftChanges
            draft={draft}
            productIds={lines.map(({ id }) => id)}
            isCustomerStopped={customer?.active === false && !isPast}
            writtenOn={
              chosenDate === null && !draft.invoiceDate && dayInShop(draft.createdAt) < today
                ? dayInShop(draft.createdAt)
                : null
            }
            comparesPrices={!isPast}
            lostPayment={!canAddPayment && draft.firstPayment !== null}
            lostDate={!canChooseDate && draft.invoiceDate !== null}
          />
        </div>
      )}
      <div className="flex min-w-0 flex-[999_1_540px] flex-col gap-5 tablet:gap-7">
        {isAddingCustomer ? (
          <CustomerForm onSaved={customerAdded} onClose={closeCustomerForm} />
        ) : (
          <Card>
            <div className="flex flex-col gap-4">
              {correcting ? (
                <div>
                  <div className="font-semibold">الزبون</div>
                  <bdi className="wrap-anywhere">{correcting.customer.fullName}</bdi>
                  {errors.customerId && (
                    <p data-problem tabIndex={-1} role="alert" className="text-danger">
                      {errors.customerId}
                    </p>
                  )}
                </div>
              ) : (
                <div ref={customerBox} className="relative">
                  <CustomerPicker
                    value={customer}
                    onChange={chooseCustomer}
                    error={customerError}
                    withStopped={canChooseDate && isPast}
                    emptyMessage={
                      canChooseDate && !isPast
                        ? 'لا يوجد زبون مطابق. إذا كان الزبون موقوفًا، اختر تاريخًا سابقًا للفاتورة أولًا.'
                        : undefined
                    }
                  />
                  {canAddCustomer && (
                    <button
                      ref={newCustomerButton}
                      type="button"
                      className={`absolute end-0 -top-2.5 text-green ${textButton}`}
                      onClick={() => setAddingCustomer(true)}
                    >
                      زبون جديد
                    </button>
                  )}
                </div>
              )}
              {canChooseDate ? (
                <Field
                  label="تاريخ الفاتورة"
                  type="date"
                  max={today}
                  value={date}
                  error={errors.invoiceDate}
                  hint={
                    isPast
                      ? 'فاتورة بتاريخ سابق. وقت إدخالها اليوم يُحفظ في سجل العمليات.'
                      : 'اليوم. اختر تاريخًا سابقًا لفاتورة قديمة من الدفتر.'
                  }
                  onChange={chooseDate}
                />
              ) : (
                <div>
                  <div className="font-semibold">تاريخ الفاتورة</div>
                  <div className="tabular-nums">
                    {formatDate(date)}
                    {date === today && '، اليوم'}
                  </div>
                </div>
              )}
              {correcting && (
                <Field
                  label="سبب التصحيح"
                  placeholder="مثال: خطأ في السعر"
                  value={reason}
                  error={errors.reason}
                  onChange={(value) => {
                    setReason(value)
                    setErrors((current) => ({ ...current, reason: undefined }))
                  }}
                />
              )}
            </div>
          </Card>
        )}
        <Card flush>
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-line px-5 py-4">
            <h2 className="text-2xl">السلع</h2>
            {canSeeProducts && (
              // In another tab, or the invoice is lost
              <Link
                to="/products"
                target="_blank"
                className="inline-flex min-h-11 items-center text-[15px]"
              >
                إدارة السلع<span className="sr-only"> في صفحة جديدة</span>
              </Link>
            )}
          </div>
          {canAddProduct ? (
            <div ref={productBox} className="border-b border-line p-5">
              <ProductPicker onSelect={addProduct} error={errors.items} />
            </div>
          ) : (
            errors.items && (
              <p data-problem tabIndex={-1} role="alert" className="px-5 pt-5 text-danger">
                {errors.items}
              </p>
            )
          )}
          {lines.length > 0 ? (
            <InvoiceLines
              lines={lines}
              comparesPrices={!isPast}
              errors={errors.lines}
              onEdit={editLine}
              onRemove={removeLine}
            />
          ) : (
            <p className="px-5 py-7 text-center text-muted">أضف سلعة واحدة على الأقل.</p>
          )}
        </Card>
      </div>
      <Card className="flex-[1_1_290px]">
        <div className="flex flex-col gap-5">
          <div className="flex flex-wrap items-baseline justify-between gap-3">
            <span className="font-semibold">مجموع الفاتورة</span>
            <Money amount={total ?? '...'} currency={false} className="text-2xl font-bold" />
          </div>
          {canAddPayment && (
            <Field
              label="دفعة أولى (اختياري)"
              hint="اتركه فارغًا إذا لم يدفع الزبون شيئًا."
              kind="amount"
              value={firstPayment}
              error={errors.firstPayment}
              onChange={(value) => {
                setFirstPayment(value)
                setErrors((current) => ({ ...current, firstPayment: undefined }))
              }}
            />
          )}
          {firstPayment && <PaymentMethods value={method} onChange={setMethod} />}
          <div ref={dueDateBox}>
            <Field
              label="تاريخ الاستحقاق (اختياري)"
              type="date"
              min={date}
              // Or the browser accepts years of six digits
              max="9999-12-31"
              value={dueDate}
              error={errors.dueDate}
              onChange={(value) => {
                setDueDate(value)
                setErrors((current) => ({ ...current, dueDate: undefined }))
              }}
            />
          </div>
          <div className="border-t border-line pt-4">
            {/* The card is narrow beside the lines, and a total has up to nine digits */}
            <Debt
              amount={debt ?? '...'}
              className={(debt?.length ?? 0) > 10 ? 'text-2xl' : 'text-[36px]'}
            />
          </div>
          {notice && <Alert tone="danger">{notice}</Alert>}
          <Button ref={reviewButton} onClick={review}>
            مراجعة الفاتورة
          </Button>
        </div>
      </Card>
    </div>
  )
}

const textButton =
  'min-h-11 min-w-11 cursor-pointer text-[15px] underline underline-offset-5 hover:text-gold-text'

/** What stays after the first payment. */
function Debt({ amount, className }: { amount: string; className: string }) {
  return (
    <div>
      <div className="text-muted">يُسجل دينًا</div>
      <Money amount={amount} className={`leading-tight font-bold ${className}`} />
    </div>
  )
}

type SaveFailureProps = { error: ApiError; restartLabel: string; onRestart: () => void }

function SaveFailure({ error, restartLabel, onRestart }: SaveFailureProps) {
  // Without an answer, or with a broken one, nobody knows whether the invoice was saved
  const isUnknown = error.status === 0 || error.status >= 500
  return (
    <Alert tone="danger">
      <p>{error.message}</p>
      {isUnknown && <p>قد تكون الفاتورة حُفظت قبل الخطأ. احفظها مرة أخرى كما هي، ولن تتكرر.</p>}
      {error.code === 'REQUEST_KEY_USED' && (
        <Button variant="secondary" className="mt-3" onClick={onRestart}>
          {restartLabel}
        </Button>
      )}
    </Alert>
  )
}

/** In a draft that was opened again. */
const stoppedProducts = (lines: InvoiceLine[]): Errors['lines'] =>
  Object.fromEntries(
    lines
      .filter(({ active }) => active === false)
      .map(({ id }) => [id, { productId: STOPPED_PRODUCT }]),
  )

const hasErrors = ({ lines, ...others }: Errors) =>
  [others, ...Object.values(lines)].some((group) => Object.values(group).some(Boolean))

/** The server names a line by its place, as in items[0].quantity. */
function fromServer(errors: Record<string, string>, sent: InvoiceLine[]): Errors {
  const found: Errors = {
    customerId: errors.customerId,
    reason: errors.reason,
    items: errors.items,
    firstPayment: errors['firstPayment.amount'],
    invoiceDate: errors.invoiceDate,
    dueDate: errors.dueDate,
    lines: {},
  }
  sent.forEach(({ id }, index) => {
    const of = (name: string) => errors[`items[${index}].${name}`]
    found.lines[id] = {
      productId: of('productId'),
      quantity: of('quantity'),
      unitPrice: of('unitPrice'),
    }
  })
  return found
}
