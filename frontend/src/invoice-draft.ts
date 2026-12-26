import type { PaymentMethod } from './payment-methods.ts'

/** An invoice that is not finished, with the texts as typed. The server checks only their size. */
export type DraftContent = {
  customerId: number | null
  /** Null for the day of the save. */
  invoiceDate: string | null
  dueDate: string | null
  firstPayment: { amount: string; method: PaymentMethod } | null
  items: { productId: number; quantity: string; unitPrice: string; listPrice: string }[]
}

/** The body of POST /api/invoices/drafts. */
export type DraftRequest = DraftContent & {
  /** Of the form. Its invoice is saved with the same one, so a form never gives two. */
  requestKey: string
  /** Of the draft that filled the form, or null. */
  version: number | null
}

/** The answer of GET /api/invoices/drafts/{id}: what was typed, and what it names as it is now. */
export type OpenedDraft = {
  id: number
  requestKey: string
  version: number
  createdBy: { id: number; fullName: string }
  createdAt: string
  updatedAt: string
  customer: { id: number; fullName: string; phone: string; active: boolean } | null
  invoiceDate: string | null
  dueDate: string | null
  firstPayment: { amount: string; method: PaymentMethod } | null
  items: {
    productId: number
    name: string
    active: boolean
    quantity: string
    unitPrice: string
    /** The price of the product when the draft was saved. */
    seenPrice: string | null
    /** Its price now. */
    listPrice: string
  }[]
}

export const isEmptyDraft = (content: DraftContent) =>
  content.customerId === null &&
  content.invoiceDate === null &&
  content.dueDate === null &&
  content.firstPayment === null &&
  content.items.length === 0

// ---- the copy for a reload or an ended session

/**
 * What is typed in this tab and not saved. sessionStorage, because it stays after a reload and after
 * the login page, no other tab reads it, and it ends with the tab. It has the number of the user and
 * no name or phone. It is removed on the way out, on the login of another user, and once it is
 * saved or given up.
 */
const COPIES = 'unsaved-invoices'

type Copy = { userId: number; draft: DraftRequest }

function read(): Copy[] {
  try {
    const copies: unknown = JSON.parse(sessionStorage.getItem(COPIES) ?? '[]')
    return Array.isArray(copies) ? (copies as Copy[]) : []
  } catch {
    // Anyone can write there
    return []
  }
}

function write(copies: Copy[]) {
  if (copies.length === 0) sessionStorage.removeItem(COPIES)
  else {
    try {
      sessionStorage.setItem(COPIES, JSON.stringify(copies))
    } catch {
      // No room. The form still works, and only a reload would lose what is typed
    }
  }
}

const withoutForm = (requestKey: string) =>
  read().filter(({ draft }) => draft.requestKey !== requestKey)

/** Again after every change. A form has one copy. */
export const keepCopy = (userId: number, draft: DraftRequest) =>
  write([...withoutForm(draft.requestKey), { userId, draft }])

export const forgetCopy = (requestKey: string) => write(withoutForm(requestKey))

export const copiesOf = (userId: number) =>
  read()
    .filter((copy) => copy.userId === userId)
    .map(({ draft }) => draft)

/** Someone else signed in on this device. */
export const forgetCopiesOfOthers = (userId: number) =>
  write(read().filter((copy) => copy.userId === userId))

export const forgetAllCopies = () => write([])
