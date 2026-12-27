import { expect, it } from 'vitest'
import { actorOf, auditActions, changesOf, subjectOf, type AuditEntry } from './audit-log.ts'

const nothing = { number: null, name: null, username: null, invoiceType: null }

type Partly = Partial<Omit<AuditEntry, 'subject'>> & { subject?: Partial<AuditEntry['subject']> }

function entry({ subject, ...rest }: Partly): AuditEntry {
  return {
    id: 1,
    createdAt: '2026-12-25T11:10:00Z',
    user: { id: 1, fullName: 'صاحب المحل' },
    action: 'UPDATE',
    entityType: 'CUSTOMER',
    entityId: 5,
    oldValues: null,
    newValues: null,
    ...rest,
    subject: { ...nothing, ...subject },
  }
}

/** Without the invisible marks around names. */
const seen = (text: string) => text.replace(/[\u2068\u2069]/g, '')

/** Each change as one line: "label: before > after", and the parts of a list between | . */
const lines = (partly: Partly) =>
  changesOf(entry(partly)).map(({ label, before, after }) => {
    const words = (value: string | string[]) => seen([value].flat().join(' | '))
    return `${label}: ${before === undefined ? '' : `${words(before)} > `}${words(after)}`
  })

const subject = (partly: Partly) => seen(subjectOf(entry(partly)))

// ---- what each operation of docs/03-system-design/audit.md holds

const lamp = { productId: 3, description: 'شاحن سريع', quantity: 2 }
const phone = { productId: 9, description: 'Samsung A15', quantity: 1 }

it('describes a new invoice with its items and their original prices', () => {
  const invoice: Partly = {
    action: 'CREATE',
    entityType: 'INVOICE',
    subject: { number: 1042, name: 'محمد العلي', invoiceType: 'SALE' },
    newValues: {
      type: 'SALE',
      items: [
        { ...lamp, unitPrice: '23.000', listPrice: '25.000', lineTotal: '46.000' },
        { ...phone, unitPrice: '100.000', listPrice: '100.000', lineTotal: '100.000' },
        { ...phone, unitPrice: '90.000', listPrice: null, lineTotal: '90.000' },
      ],
      dueDate: null,
      invoiceNo: 1042,
      customerId: 5,
      invoiceDate: '2026-12-01',
      totalAmount: '236.000',
      customerName: 'محمد العلي',
    },
  }
  expect(subject(invoice)).toBe('فاتورة 1042، محمد العلي')
  expect(lines(invoice)).toEqual([
    'تاريخ الفاتورة: 01/12/2026',
    'البنود: شاحن سريع، الكمية 2، السعر 23.000 بدل 25.000، المجموع 46.000' +
      ' | Samsung A15، الكمية 1، السعر 100.000، المجموع 100.000' +
      ' | Samsung A15، الكمية 1، السعر 90.000، المجموع 90.000',
    'المجموع: 236.000',
  ])
})

it('describes an old debt', () => {
  const debt: Partly = {
    action: 'CREATE',
    entityType: 'INVOICE',
    subject: { number: 1050, name: 'سارة حداد', invoiceType: 'OPENING_BALANCE' },
    newValues: {
      type: 'OPENING_BALANCE',
      notes: 'صفحة 12',
      invoiceNo: 1050,
      customerId: 5,
      invoiceDate: '2025-03-10',
      totalAmount: '40.000',
      customerName: 'سارة حداد',
    },
  }
  expect(subject(debt)).toBe('دين قديم 1050، سارة حداد')
  expect(lines(debt)).toEqual(['تاريخ الدين: 10/03/2025', 'المجموع: 40.000', 'ملاحظة: صفحة 12'])
  expect(
    lines({
      ...debt,
      action: 'VOID',
      oldValues: { status: 'UNPAID', reason: null, remaining: '40.000' },
      newValues: { status: 'VOIDED', reason: 'مكرر', remaining: null },
    }),
  ).toEqual(['الحالة: غير مدفوع > ملغى', 'المتبقي: 40.000 > لا شيء', 'السبب: مكرر'])
})

it('describes a corrected invoice and its replacement', () => {
  const wrong: Partly = {
    action: 'CORRECT',
    entityType: 'INVOICE',
    subject: { number: 1042, name: 'محمد العلي', invoiceType: 'SALE' },
    oldValues: {
      items: [{ ...lamp, unitPrice: '25.000', listPrice: '25.000', lineTotal: '50.000' }],
      reason: null,
      dueDate: null,
      totalAmount: '50.000',
      replacementId: null,
      replacementNo: null,
    },
    newValues: {
      items: [
        { ...lamp, quantity: 1, unitPrice: '25.000', listPrice: '25.000', lineTotal: '25.000' },
      ],
      reason: 'خطأ في الكمية',
      dueDate: '2027-01-15',
      totalAmount: '25.000',
      replacementId: 77,
      replacementNo: 1043,
    },
  }
  expect(lines(wrong)).toEqual([
    'تاريخ الاستحقاق: فارغ > 15/01/2027',
    'البنود: شاحن سريع، الكمية 2، السعر 25.000، المجموع 50.000' +
      ' > شاحن سريع، الكمية 1، السعر 25.000، المجموع 25.000',
    'المجموع: 50.000 > 25.000',
    'الفاتورة البديلة: 1043',
    'السبب: خطأ في الكمية',
  ])
  expect(
    lines({ ...wrong, action: 'CREATE', oldValues: null, newValues: { replacesNo: 1042 } }),
  ).toEqual(['بدل الفاتورة: 1042'])
})

it('describes a voided payment, and a corrected one', () => {
  const payment: Partly = { entityType: 'PAYMENT', subject: { number: 2094, name: 'محمد العلي' } }
  expect(
    lines({
      ...payment,
      action: 'VOID',
      oldValues: { status: 'ACTIVE', reason: null, amount: '50.000' },
      newValues: { status: 'VOIDED', reason: 'مكررة', amount: null },
    }),
  ).toEqual(['الحالة: فعالة > ملغاة', 'المبلغ: 50.000 > لا شيء', 'السبب: مكررة'])
  const share = { invoiceId: 1, invoiceNo: 1036 }
  expect(
    lines({
      ...payment,
      action: 'CORRECT',
      oldValues: {
        amount: '50.000',
        reason: null,
        allocations: [{ ...share, amount: '50.000' }],
        replacementId: null,
        replacementNo: null,
      },
      newValues: {
        amount: '5.000',
        reason: 'خطأ في المبلغ',
        allocations: [{ ...share, amount: '5.000' }],
        replacementId: 95,
        replacementNo: 2095,
      },
    }),
  ).toEqual([
    'المبلغ: 50.000 > 5.000',
    'على الفاتورة: 1036، المبلغ 50.000 > 1036، المبلغ 5.000',
    'الإيصال البديل: R-2095',
    'السبب: خطأ في المبلغ',
  ])
  expect(lines({ ...payment, action: 'CREATE', newValues: { replacesNo: 2094 } })).toEqual([
    'بدل الإيصال: R-2094',
  ])
})

it('names the invoices that were chosen for a payment', () => {
  const newValues = {
    chosenInvoices: [
      { invoiceId: 1, invoiceNo: 1036 },
      { invoiceId: 2, invoiceNo: 1042 },
    ],
    allocations: [{ amount: '30.000', invoiceId: 1, invoiceNo: 1036 }],
  }
  expect(lines({ action: 'CREATE', entityType: 'PAYMENT', newValues })).toEqual([
    'اختار الفواتير: 1036 | 1042',
    'على الفاتورة: 1036، المبلغ 30.000',
  ])
})

it('describes a payment and the invoices it went to', () => {
  const payment: Partly = {
    action: 'CREATE',
    entityType: 'PAYMENT',
    subject: { number: 2094, name: 'محمد العلي' },
    newValues: {
      amount: '50.000',
      method: 'CLIQ',
      paidAt: '2026-12-25',
      receiptNo: 2094,
      customerId: 5,
      allocations: [
        { amount: '30.000', invoiceId: 1, invoiceNo: 1036 },
        { amount: '20.000', invoiceId: 2, invoiceNo: 1042 },
      ],
      customerName: 'محمد العلي',
    },
  }
  expect(subject(payment)).toBe('دفعة R-2094، محمد العلي')
  expect(lines(payment)).toEqual([
    'المبلغ: 50.000',
    'طريقة الدفع: كليك',
    'تاريخ الدفعة: 25/12/2026',
    'على الفاتورة: 1036، المبلغ 30.000 | 1042، المبلغ 20.000',
  ])
  expect(
    lines({
      ...payment,
      action: 'CORRECT',
      oldValues: { amount: '25.000', replacementNo: null },
      newValues: { amount: '20.000', replacementNo: 2095 },
    }),
  ).toEqual(['المبلغ: 25.000 > 20.000', 'الإيصال البديل: R-2095'])
})

it.each<[string, Partly, string, string[]]>([
  [
    'a customer',
    {
      action: 'CREATE',
      subject: { name: 'هبة ناصر' },
      newValues: { phone: '0790000101', active: true, address: null, fullName: 'هبة ناصر' },
    },
    'زبون: هبة ناصر',
    ['الهاتف: 0790000101', 'الحالة: فعال'],
  ],
  [
    'a customer who got another name since',
    {
      action: 'CREATE',
      subject: { name: 'هبة ناصر' },
      newValues: { fullName: 'هبه' },
    },
    'زبون: هبة ناصر',
    ['الاسم: هبه'],
  ],
  [
    'an address that was added, and a phone',
    {
      subject: { name: 'هبة ناصر' },
      oldValues: { phone: '0790000101', address: null },
      newValues: { phone: '0790000102', address: 'ماركا' },
    },
    'زبون: هبة ناصر',
    ['الهاتف: 0790000101 > 0790000102', 'العنوان: فارغ > ماركا'],
  ],
  [
    'a stopped customer',
    {
      action: 'DEACTIVATE',
      subject: { name: 'هبة ناصر' },
      oldValues: { active: true },
      newValues: { active: false },
    },
    'زبون: هبة ناصر',
    ['الحالة: فعال > موقوف'],
  ],
  [
    'a product',
    {
      entityType: 'PRODUCT',
      subject: { name: 'بطاقة 5' },
      oldValues: { brand: 'Zain', barcode: '12', faceValue: null, defaultPrice: '5.000' },
      newValues: { brand: null, barcode: '13', faceValue: '5.000', defaultPrice: '5.250' },
    },
    'سلعة: بطاقة 5',
    [
      'الشركة: Zain > فارغ',
      'الباركود: 12 > 13',
      'السعر: 5.000 > 5.250',
      'قيمة الرصيد: فارغ > 5.000',
    ],
  ],
  [
    'a stopped product',
    {
      action: 'ACTIVATE',
      entityType: 'PRODUCT',
      subject: { name: 'بطاقة 5' },
      oldValues: { active: false },
      newValues: { active: true },
    },
    'سلعة: بطاقة 5',
    ['الحالة: موقوفة > متاحة'],
  ],
  [
    'a first photo',
    {
      entityType: 'PRODUCT',
      subject: { name: 'بطاقة 5' },
      oldValues: { image: null },
      newValues: { image: '0b8f7c1e.jpg' },
    },
    'سلعة: بطاقة 5',
    ['الصورة: دون صورة > صورة'],
  ],
  [
    'a deleted category',
    {
      action: 'DELETE',
      entityType: 'CATEGORY',
      subject: { name: 'صيانة' },
      oldValues: { card: false, name: 'صيانة' },
    },
    'تصنيف: صيانة',
    ['بطاقات شحن: لا'],
  ],
  [
    'a new user',
    {
      action: 'CREATE',
      entityType: 'USER',
      subject: { name: 'سارة', username: 'sara' },
      newValues: {
        role: 'VIEWER',
        active: true,
        fullName: 'سارة',
        username: 'sara',
        permissions: [],
        mustChangePassword: true,
      },
    },
    'مستخدم: سارة',
    ['اسم المستخدم: sara', 'الدور: مشاهدة فقط', 'كلمة سر مؤقتة: نعم', 'الحالة: فعال'],
  ],
  [
    'a role and its permissions',
    {
      entityType: 'USER',
      subject: { name: 'سارة', username: 'sara' },
      oldValues: { role: 'VIEWER', permissions: [] },
      newValues: {
        role: 'CUSTOM',
        permissions: ['CUSTOMERS:view', 'CUSTOMERS:create', 'AUDIT_LOGS:view'],
      },
    },
    'مستخدم: سارة',
    [
      'الدور: مشاهدة فقط > صلاحيات مخصصة',
      'الصلاحيات: حسب الدور > الزبائن: مشاهدة وإضافة | سجل العمليات: مشاهدة',
    ],
  ],
  [
    'a locked account',
    {
      action: 'LOCK',
      entityType: 'USER',
      subject: { name: 'سارة', username: 'sara' },
      newValues: { lockedUntil: '2026-12-25T21:30:00Z' },
    },
    'حساب sara',
    ['مقفل حتى: 26/12/2026، 00:30'],
  ],
  [
    'a login',
    { action: 'LOGIN', entityType: 'USER', subject: { name: 'سارة', username: 'sara' } },
    'حساب sara',
    [],
  ],
  [
    'a login with an unknown name',
    { action: 'LOGIN_FAILED', entityType: 'USER', entityId: null },
    'حساب غير معروف',
    [],
  ],
  [
    'the settings',
    {
      entityType: 'SETTINGS',
      oldValues: { lateDays: 30, shopPhone: null },
      newValues: { lateDays: 45, shopPhone: '0790000103' },
    },
    'إعدادات المحل',
    ['هاتف المحل: فارغ > 0790000103', 'يتأخر الزبون بعد (يوم): 30 > 45'],
  ],
  [
    'a backup',
    {
      action: 'CREATE',
      entityType: 'BACKUP',
      newValues: { fileName: 'debts-20261226-2300-0a1b2c3d.zip', kind: 'AUTO' },
    },
    'نسخة احتياطية',
    ['اسم الملف: debts-20261226-2300-0a1b2c3d.zip', 'نوع النسخة: تلقائية'],
  ],
  [
    'a restore',
    {
      action: 'RESTORE',
      entityType: 'BACKUP',
      newValues: {
        fileName: 'debts-20261226-2300-0a1b2c3d.zip',
        backupCreatedAt: '2026-12-26T20:00:01.783614405Z',
        previousFileName: 'debts-20261227-1000-0a1b2c3d.zip',
      },
    },
    'نسخة احتياطية',
    [
      'اسم الملف: debts-20261226-2300-0a1b2c3d.zip',
      'تاريخ النسخة: 26/12/2026، 23:00',
      'ملف البيانات السابقة: debts-20261227-1000-0a1b2c3d.zip',
    ],
  ],
])('describes %s', (_, partly, on, changes) => {
  expect(subject(partly)).toBe(on)
  expect(lines(partly)).toEqual(changes)
})

it.each([
  ['غيّرها صاحب الحساب', 5, { mustChangePassword: false }],
  // An ADMIN gives another one before the first was changed, so nothing is different
  ['عُيّنت كلمة سر مؤقتة', 1, null],
  ['عُيّنت كلمة سر مؤقتة', 1, { mustChangePassword: true }],
  // An ADMIN on the page of the users, for himself
  ['عُيّنت كلمة سر مؤقتة', 5, { mustChangePassword: true }],
  // The command reset-admin
  ['عُيّنت كلمة سر مؤقتة', null, { mustChangePassword: true }],
])('says how a password changed: %s', (words, userId, newValues) => {
  const user = userId === null ? null : { id: userId, fullName: 'سارة' }
  const change: Partly = { action: 'PASSWORD_CHANGE', entityType: 'USER', user, newValues }
  expect(lines(change)).toEqual([`كلمة السر: ${words}`])
})

it('says who did it, also without a signed-in user', () => {
  expect(actorOf(entry({}))).toBe('صاحب المحل')
  expect(actorOf(entry({ user: null, action: 'LOGIN_FAILED' }))).toBe('غير معروف')
  expect(actorOf(entry({ user: null, action: 'CREATE' }))).toBe('النظام')
})

// ---- what later stories may write

it('shows an unknown field, value and entity as they are stored', () => {
  const later: Partly = {
    entityType: 'SUPPLIER',
    oldValues: { rate: '1.250', method: 'CASH', role: 'ADMIN', status: 'UNPAID' },
    newValues: {
      rate: null,
      method: 'VISA',
      role: 'OWNER',
      status: 'FROZEN',
      since: '2026-12-25',
      seenAt: '2026-12-25T11:10:00Z',
      open: true,
      tags: ['a', 2, null],
      deep: { reason: 'خطأ', list: [{ x: 1 }], none: {} },
    },
  }
  expect(subject(later)).toBe('SUPPLIER: رقم 5')
  expect(lines(later)).toEqual([
    'الدور: صلاحية كاملة > OWNER',
    'الحالة: غير مدفوعة > FROZEN',
    'طريقة الدفع: نقدًا > VISA',
    'rate: 1.250 > فارغ',
    'since: فارغ > 25/12/2026',
    'seenAt: فارغ > 25/12/2026، 14:10',
    'open: فارغ > نعم',
    'tags: فارغ > a | 2 | فارغ',
    'deep: فارغ > السبب: خطأ، list: x: 1، none: فارغ',
  ])
})

it('shows a known field of an unexpected kind', () => {
  const odd = {
    items: 'x',
    permissions: { a: 1 },
    allocations: [7, null, { invoiceNo: 1036, amount: '5.000', note: 'كاش' }],
    active: 'maybe',
    image: 5,
    constructor: 'y',
  }
  expect(lines({ action: 'CREATE', newValues: odd })).toEqual([
    'الصورة: صورة',
    'الصلاحيات: a: 1',
    'الحالة: maybe',
    'البنود: x',
    'على الفاتورة: 7 | فارغ | 1036، المبلغ 5.000، note: كاش',
    'constructor: y',
  ])
})

it('has a name for every action of the server', () => {
  // As in AuditAction.java
  const actions = `CREATE UPDATE DEACTIVATE ACTIVATE DELETE VOID CORRECT LOGIN LOGIN_FAILED LOCK
    PASSWORD_CHANGE RESTORE CONNECT DISCONNECT`
  expect(Object.keys(auditActions).sort()).toEqual(actions.split(/\s+/).sort())
})

// ---- the drafts of the invoices (S-44)

const draftValues = {
  customerId: 5,
  customerName: 'محمد العلي',
  dueDate: '2027-01-25',
  firstPayment: { amount: '60', method: 'CLIQ' },
  items: [{ ...lamp, quantity: '٢', unitPrice: '23', listPrice: '25.000' }],
}

it('describes a new draft with the texts as typed, and no total', () => {
  const draft: Partly = {
    action: 'CREATE',
    entityType: 'INVOICE_DRAFT',
    subject: { name: 'محمد العلي' },
    newValues: draftValues,
  }
  expect(subject(draft)).toBe('مسودة فاتورة: محمد العلي')
  const words = lines(draft)
  expect(words).toContain('الدفعة الأولى: 60، كليك')
  expect(words.join()).toContain('شاحن سريع')
  expect(words.join()).not.toContain('المجموع')
})

it('says whose draft was deleted, and the invoice that it became', () => {
  const words = lines({
    action: 'DELETE',
    entityType: 'INVOICE_DRAFT',
    subject: { name: 'محمد العلي' },
    oldValues: { ...draftValues, ownerName: 'سارة' },
    newValues: { invoiceNo: 1043 },
  })
  expect(words).toContain('صاحب المسودة: سارة')
  expect(words).toContain('حُفظت فاتورة برقم: 1043')
  expect(words.join()).not.toContain('>')
})

it('shows only the changed part of a first payment', () => {
  const words = lines({
    entityType: 'INVOICE_DRAFT',
    oldValues: { firstPayment: { amount: '60' } },
    newValues: { firstPayment: { amount: '70' } },
  })
  expect(words).toEqual(['الدفعة الأولى: 60 > 70'])
})

it('describes the names of a brand', () => {
  const names: Partly = {
    entityType: 'BRAND',
    subject: { name: 'Samsung' },
    oldValues: { searchNames: null },
    newValues: { searchNames: 'سامسونج، جالكسي' },
  }
  expect(subject(names)).toBe('أسماء شركة: Samsung')
  expect(lines(names)).toEqual(['أسماء البحث: لا أسماء > سامسونج، جالكسي'])
})
