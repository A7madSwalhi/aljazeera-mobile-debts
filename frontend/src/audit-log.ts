import { methodNames, type PaymentMethod } from './payment-methods.ts'
import { actionNames as permissionNames, permissionSections } from './pages/user-permissions.ts'
import { backupKinds } from './backups.ts'
import { roleNames } from './permissions.ts'
import { formatDate, formatMoment } from './shop-date.ts'

/**
 * The log in Arabic words. What each line holds is in docs/03-system-design/audit.md. A field, an
 * action or a value that is not here yet is shown as it is stored, and never breaks the page.
 */

type Values = Record<string, unknown>

/** One line of GET /api/audit-logs. */
export type AuditEntry = {
  id: number
  createdAt: string
  /** Null when nobody was signed in. */
  user: { id: number; fullName: string } | null
  action: string
  entityType: string
  entityId: number | null
  /** What the line is about, by its present name. */
  subject: {
    number: number | null
    name: string | null
    username: string | null
    invoiceType: string | null
  }
  /** The changed fields only. */
  oldValues: Values | null
  newValues: Values | null
}

/** A list has a line for each of its parts. */
type Words = string | string[]

/** One field of a line. Without `before` there is only one value to show. */
export type Change = { field: string; label: string; before?: Words; after: Words }

const EMPTY = 'فارغ'

/** The order of the filter too. */
export const auditActions: Record<
  string,
  { name: string; tone: 'ok' | 'ink' | 'warn' | 'danger' }
> = {
  CREATE: { name: 'إضافة', tone: 'ok' },
  UPDATE: { name: 'تعديل', tone: 'ink' },
  CORRECT: { name: 'تصحيح', tone: 'warn' },
  VOID: { name: 'إلغاء', tone: 'danger' },
  DEACTIVATE: { name: 'إيقاف', tone: 'warn' },
  ACTIVATE: { name: 'إعادة تفعيل', tone: 'ok' },
  DELETE: { name: 'حذف', tone: 'danger' },
  LOGIN: { name: 'دخول', tone: 'ink' },
  LOGIN_FAILED: { name: 'دخول فاشل', tone: 'danger' },
  LOCK: { name: 'قفل الحساب', tone: 'danger' },
  PASSWORD_CHANGE: { name: 'تغيير كلمة السر', tone: 'ink' },
  RESTORE: { name: 'استعادة نسخة', tone: 'warn' },
  CONNECT: { name: 'ربط', tone: 'ok' },
  DISCONNECT: { name: 'فصل', tone: 'warn' },
}

const accountActions = ['LOGIN', 'LOGIN_FAILED', 'LOCK', 'PASSWORD_CHANGE']

/** Keeps the order of the words around a name in English letters. The marks are not visible. */
function isolate(value: unknown): string {
  const text = String(value)
  return /[a-z]/i.test(text) ? `\u2068${text}\u2069` : text
}

/** What the line is about: فاتورة 1042، محمد العلي. */
export function subjectOf({ action, entityType, entityId, subject }: AuditEntry): string {
  const { number, name, username, invoiceType } = subject
  // Without a name, at least the number of the row
  const called = isolate(name ?? (entityId === null ? 'غير معروف' : `رقم ${entityId}`))
  const numbered = (kind: string, text: string) =>
    number === null ? `${kind}: ${called}` : `${kind} ${isolate(text)}، ${called}`

  switch (entityType) {
    case 'INVOICE':
      return numbered(invoiceType === 'OPENING_BALANCE' ? 'دين قديم' : 'فاتورة', `${number}`)
    case 'INVOICE_DRAFT':
      return `مسودة فاتورة: ${called}`
    case 'PAYMENT':
      return numbered('دفعة', receipt(number))
    case 'CUSTOMER':
      return `زبون: ${called}`
    case 'PRODUCT':
      return `سلعة: ${called}`
    case 'BRAND':
      return `أسماء شركة: ${called}`
    case 'CATEGORY':
      return `تصنيف: ${called}`
    case 'USER':
      return accountActions.includes(action)
        ? `حساب ${username === null ? called : isolate(username)}`
        : `مستخدم: ${called}`
    case 'SETTINGS':
      return 'إعدادات المحل'
    case 'BACKUP':
      return 'نسخة احتياطية'
    case 'GOOGLE_DRIVE':
      return 'النسخ إلى Google Drive'
    default:
      return `${entityType}: ${called}`
  }
}

/** Who did it. Without a user it was the first setup, a command, or a schedule. */
export const actorOf = ({ action, user }: AuditEntry) =>
  user?.fullName ?? (action === 'LOGIN_FAILED' ? 'غير معروف' : 'النظام')

export function changesOf(entry: AuditEntry): Change[] {
  if (entry.action === 'PASSWORD_CHANGE') return [passwordChange(entry)]
  const { oldValues, newValues } = entry
  const names = new Set([...Object.keys(oldValues ?? {}), ...Object.keys(newValues ?? {})])
  const known = Object.keys(fields).filter((name) => names.has(name))
  const unknown = [...names].filter((name) => !fieldOf(name))

  return [...known, ...unknown].flatMap((name): Change[] => {
    const before = oldValues?.[name]
    const after = newValues?.[name]
    // The row numbers are for the system, and the name or the number of the same thing is beside them
    if (hidden.has(name)) return []
    const { label, words } = fieldOf(name) ?? { label: name, words: plain }
    const text = typeof label === 'string' ? label : label(entry)

    // A new thing, a deleted one, or what was written about the operation itself
    if (!oldValues || !newValues || entry.action === 'DELETE' || details.has(name)) {
      const value = isEmpty(after) ? before : after
      return isEmpty(value) || isInSubject(name, value, entry)
        ? []
        : [{ field: name, label: text, after: words(value, entry) }]
    }
    return [
      {
        field: name,
        label: text,
        before: isEmpty(before) ? emptyWords(name) : words(before, entry),
        after: isEmpty(after) ? emptyWords(name) : words(after, entry),
      },
    ]
  })
}

/** Its values cannot tell: a second temporary password changes nothing in them. */
function passwordChange({ user, entityId, newValues }: AuditEntry): Change {
  const own = user !== null && user.id === entityId && newValues?.mustChangePassword !== true
  return {
    field: 'password',
    label: 'كلمة السر',
    after: own ? 'غيّرها صاحب الحساب' : 'عُيّنت كلمة سر مؤقتة',
  }
}

const isEmpty = (value: unknown) =>
  value === null ||
  value === undefined ||
  (typeof value === 'object' && Object.keys(value).length === 0)

const emptyWords = (name: string) => emptyNames[name] ?? EMPTY
const emptyNames: Record<string, string | undefined> = {
  image: 'دون صورة',
  searchNames: 'لا أسماء',
  // Only a CUSTOM user has a list
  permissions: 'حسب الدور',
  // A voided invoice or payment does not count any more
  remaining: 'لا شيء',
  amount: 'لا شيء',
}

/** Beside it already, unless the name has changed since. */
function isInSubject(name: string, value: unknown, { subject }: AuditEntry) {
  if (name === 'invoiceNo' || name === 'receiptNo') return value === subject.number
  if (name === 'type') return value === subject.invoiceType
  return ['name', 'fullName', 'customerName'].includes(name) && value === subject.name
}

// ---- values

type Field = {
  label: string | ((entry: AuditEntry) => string)
  words: (value: unknown, entry: AuditEntry) => Words
}

/** What a field nobody described yet looks like: readable, whatever it holds. */
function plain(value: unknown): Words {
  if (Array.isArray(value)) return value.map(inline)
  return inline(value)
}

function inline(value: unknown): string {
  if (isEmpty(value)) return EMPTY
  if (typeof value === 'boolean') return value ? 'نعم' : 'لا'
  if (Array.isArray(value)) return value.map(inline).join('، ')
  if (typeof value === 'object')
    return Object.entries(value as Values)
      .map(([name, inner]) => {
        const label = fieldOf(name)?.label
        return `${typeof label === 'string' ? label : isolate(name)}: ${inline(inner)}`
      })
      .join('، ')
  const text = String(value)
  if (/^\d{4}-\d{2}-\d{2}$/.test(text)) return formatDate(text)
  if (/^\d{4}-\d{2}-\d{2}T[\d:.]+Z$/.test(text)) return formatMoment(text)
  return isolate(text)
}

/** A fixed set of values. One that is not in it is shown as it is stored. */
const oneOf =
  (names: Record<string, string>) =>
  (value: unknown): string =>
    names[String(value)] ?? inline(value)

/** A list whose parts are described by their fields. */
const listOf = (describe: (part: Values) => string) => (value: unknown) =>
  Array.isArray(value)
    ? value.map((part) =>
        part !== null && typeof part === 'object' ? describe(part as Values) : inline(part),
      )
    : plain(value)

const receipt = (number: unknown) => `R-${String(number)}`

const isOldDebt = ({ subject }: AuditEntry) => subject.invoiceType === 'OPENING_BALANCE'

/** Of an invoice, and of an old debt, whose name is masculine. */
const statuses: Record<string, [ofInvoice: string, ofDebt: string]> = {
  UNPAID: ['غير مدفوعة', 'غير مدفوع'],
  PARTIALLY_PAID: ['مدفوعة جزئيًا', 'مدفوع جزئيًا'],
  PAID: ['مسددة', 'مسدد'],
  VOIDED: ['ملغاة', 'ملغى'],
  // A payment that counts
  ACTIVE: ['فعالة', 'فعال'],
}

/** BR-20: the original price beside the price of the sale, when they differ. */
function item({ description, quantity, unitPrice, listPrice, lineTotal, ...others }: Values) {
  // A draft has the texts as typed, and no total
  const total = lineTotal === undefined ? [] : [`المجموع ${inline(lineTotal)}`]
  const price =
    isEmpty(listPrice) || listPrice === unitPrice
      ? inline(unitPrice)
      : `${inline(unitPrice)} بدل ${inline(listPrice)}`
  return [
    inline(description),
    `الكمية ${inline(quantity)}`,
    `السعر ${price}`,
    ...total,
    ...rest(others),
  ].join('، ')
}

/** In a draft. A change of one of them has only that one. */
function firstPayment(value: unknown): Words {
  if (value === null || typeof value !== 'object') return plain(value)
  const { amount, method, ...others } = value as Values
  const name = isEmpty(method) ? [] : [methodNames[method as PaymentMethod] ?? inline(method)]
  return [...(isEmpty(amount) ? [] : [inline(amount)]), ...name, ...rest(others)].join('، ')
}

function allocation({ invoiceNo, amount, ...others }: Values) {
  return [inline(invoiceNo), `المبلغ ${inline(amount)}`, ...rest(others)].join('، ')
}

function chosenInvoice({ invoiceNo, ...others }: Values) {
  return [inline(invoiceNo), ...rest(others)].join('، ')
}

/** The fields of a part that this version does not know. */
function rest(values: Values): string[] {
  const names = Object.keys(values).filter((name) => !hidden.has(name) && !isEmpty(values[name]))
  return names.map((name) => inline({ [name]: values[name] }))
}

/** CUSTOMERS:view and CUSTOMERS:edit are one line: الزبائن: مشاهدة وتعديل. */
function permissions(value: unknown): Words {
  if (!Array.isArray(value)) return plain(value)
  const bySection = new Map<string, string[]>()
  for (const name of value.map(String)) {
    const [resource = '', action = ''] = name.split(':')
    const word = (permissionNames as Record<string, string>)[action] ?? isolate(action)
    bySection.set(resource, [...(bySection.get(resource) ?? []), word])
  }
  return [...bySection].map(([resource, actions]) => {
    const section = permissionSections.find((one) => one.resource === resource)
    return `${section?.name ?? isolate(resource)}: ${actions.join(' و')}`
  })
}

const hidden = new Set(['customerId', 'productId', 'invoiceId', 'replacementId', 'replacesId'])

/** Stored with an operation, and never a value that it changed. */
const details = new Set(['reason', 'replacementNo', 'replacesNo', 'ownerName'])

const text = (label: Field['label']): Field => ({ label, words: plain })

/** In the order they are shown. */
const fields: Record<string, Field> = {
  // A draft that became an invoice
  invoiceNo: text(({ entityType }) =>
    entityType === 'INVOICE_DRAFT' ? 'حُفظت فاتورة برقم' : 'رقم الفاتورة',
  ),
  ownerName: text('صاحب المسودة'),
  receiptNo: { label: 'رقم الإيصال', words: (value) => isolate(receipt(value)) },
  type: { label: 'النوع', words: oneOf({ SALE: 'فاتورة', OPENING_BALANCE: 'دين قديم' }) },
  customerName: text('الزبون'),
  name: text('الاسم'),
  fullName: text('الاسم'),
  username: text('اسم المستخدم'),
  phone: text('الهاتف'),
  address: text('العنوان'),
  categoryName: text('التصنيف'),
  card: text('بطاقات شحن'),
  brand: text('الشركة'),
  barcode: text('الباركود'),
  // Other names of a brand, for the search
  searchNames: text('أسماء البحث'),
  defaultPrice: text('السعر'),
  faceValue: text('قيمة الرصيد'),
  // The name of the file says nothing to people
  image: { label: 'الصورة', words: () => 'صورة' },
  role: { label: 'الدور', words: oneOf(roleNames) },
  permissions: { label: 'الصلاحيات', words: permissions },
  mustChangePassword: text('كلمة سر مؤقتة'),
  active: {
    label: 'الحالة',
    words: (value, { entityType }) => {
      const [active, stopped] = entityType === 'PRODUCT' ? ['متاحة', 'موقوفة'] : ['فعال', 'موقوف']
      return value === true ? active : value === false ? stopped : inline(value)
    },
  },
  status: {
    label: 'الحالة',
    words: (value, entry) => statuses[String(value)]?.[isOldDebt(entry) ? 1 : 0] ?? inline(value),
  },
  lockedUntil: text('مقفل حتى'),
  invoiceDate: text((entry) => (isOldDebt(entry) ? 'تاريخ الدين' : 'تاريخ الفاتورة')),
  dueDate: text('تاريخ الاستحقاق'),
  items: { label: 'البنود', words: listOf(item) },
  firstPayment: { label: 'الدفعة الأولى', words: firstPayment },
  totalAmount: text('المجموع'),
  amount: text('المبلغ'),
  method: { label: 'طريقة الدفع', words: oneOf(methodNames) },
  paidAt: text('تاريخ الدفعة'),
  chosenInvoices: { label: 'اختار الفواتير', words: listOf(chosenInvoice) },
  allocations: { label: 'على الفاتورة', words: listOf(allocation) },
  remaining: text('المتبقي'),
  replacementNo: {
    label: ({ entityType }) => (entityType === 'PAYMENT' ? 'الإيصال البديل' : 'الفاتورة البديلة'),
    words: numberOf,
  },
  replacesNo: {
    label: ({ entityType }) => (entityType === 'PAYMENT' ? 'بدل الإيصال' : 'بدل الفاتورة'),
    words: numberOf,
  },
  notes: text('ملاحظة'),
  reason: text('السبب'),
  // The settings of the shop
  shopName: text('اسم المحل'),
  shopPhone: text('هاتف المحل'),
  shopAddress: text('عنوان المحل'),
  lateDays: text('يتأخر الزبون بعد (يوم)'),
  backupTime: text('وقت النسخة اليومية'),
  backupKeep: text('عدد النسخ المحفوظة'),
  // A backup
  fileName: text('اسم الملف'),
  kind: { label: 'نوع النسخة', words: oneOf(backupKinds) },
  backupCreatedAt: text('تاريخ النسخة'),
  previousFileName: text('ملف البيانات السابقة'),
  // The connection to Google Drive
  googleAccount: text('حساب Google'),
}

/** Not one of the names every object has, such as constructor. */
function fieldOf(name: string): Field | undefined {
  return Object.hasOwn(fields, name) ? fields[name] : undefined
}

function numberOf(value: unknown, { entityType }: AuditEntry) {
  return isolate(entityType === 'PAYMENT' ? receipt(value) : value)
}
