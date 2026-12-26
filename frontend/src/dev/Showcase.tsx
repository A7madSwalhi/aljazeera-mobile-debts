import { useState, type ReactNode } from 'react'
import { Alert } from '../components/Alert.tsx'
import { Badge } from '../components/Badge.tsx'
import { Button } from '../components/Button.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Card } from '../components/Card.tsx'
import { Checkbox } from '../components/Checkbox.tsx'
import { Combobox } from '../components/Combobox.tsx'
import { ConfirmStep } from '../components/ConfirmStep.tsx'
import { Dialog } from '../components/Dialog.tsx'
import { Field } from '../components/Field.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { Phone } from '../components/Phone.tsx'
import { Select } from '../components/Select.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'

type Debtor = { no: number; name: string; phone: string; last: string; due: string; late: boolean }

// بيانات تجريبية من design/screens/desktop/Main.png
const debtors: Debtor[] = [
  {
    no: 1,
    name: 'خالد النمر',
    phone: '0790000103',
    last: '02/11/2026',
    due: '320.000',
    late: true,
  },
  {
    no: 2,
    name: 'محمد العلي',
    phone: '0790000101',
    last: '25/12/2026',
    due: '150.000',
    late: false,
  },
  { no: 3, name: 'سارة حداد', phone: '0780000102', last: '18/12/2026', due: '85.500', late: false },
  { no: 4, name: 'رنا عودة', phone: '0770000105', last: 'لم تدفع بعد', due: '70.000', late: true },
  { no: 5, name: 'ليث قاسم', phone: '0790000104', last: '10/12/2026', due: '42.250', late: false },
]

const columns: LedgerColumn<Debtor>[] = [
  { key: 'no', header: 'م', cell: (row) => row.no, tableOnly: true },
  { key: 'name', header: 'الزبون', cell: (row) => row.name, rowHeader: true },
  { key: 'phone', header: 'الهاتف', cell: (row) => <Phone number={row.phone} /> },
  {
    key: 'last',
    header: 'آخر دفعة',
    cell: (row) => (
      <>
        <span>{row.last}</span>
        {row.late && (
          <span className="ms-2.5">
            <Badge tone="warn">متأخر</Badge>
          </span>
        )}
      </>
    ),
  },
  {
    key: 'due',
    header: 'المتبقي (د.أ)',
    cell: (row) => <Money amount={row.due} currency={false} className="text-xl font-bold" />,
  },
  {
    key: 'action',
    header: 'الإجراء',
    cell: () => (
      <a href="#payment" className="inline-flex min-h-11 items-center font-bold whitespace-nowrap">
        تسجيل دفعة
      </a>
    ),
  },
]

/** Development only: every shared component in one place. See main.tsx. */
export default function Showcase() {
  return (
    <main className="mx-auto flex max-w-[1120px] flex-col gap-8 px-3.5 py-5 tablet:px-8 tablet:py-9">
      <div>
        <h1 className="text-[34px] leading-normal">إجمالي الديون على الزبائن</h1>
        <Money amount="667.750" className="text-[56px] leading-tight font-bold" />
      </div>
      <Debtors />
      <Buttons />
      <Fields />
      <Messages />
      <Confirm />
      <Dialogs />
      <States />
    </main>
  )
}

function Debtors() {
  const [query, setQuery] = useState('')
  const [lateOnly, setLateOnly] = useState(false)
  const [page, setPage] = useState(0)
  const found = debtors.filter((row) => row.name.includes(query) && (row.late || !lateOnly))
  const size = 3

  function filter(apply: () => void) {
    apply()
    setPage(0)
  }

  return (
    <Card flush>
      <div className="flex flex-wrap gap-3 border-b border-line px-5 py-4">
        <Field
          className="flex-[1_1_260px]"
          label="بحث في المدينين"
          hideLabel
          type="search"
          placeholder="اسم الزبون أو رقم الهاتف"
          value={query}
          onChange={(value) => filter(() => setQuery(value))}
        />
        <Button
          variant="secondary"
          aria-pressed={lateOnly}
          onClick={() => filter(() => setLateOnly(!lateOnly))}
        >
          المتأخرون فقط
        </Button>
        <a href="#invoice" className={buttonClass()}>
          فاتورة جديدة
        </a>
      </div>
      {found.length > 0 ? (
        <LedgerTable
          caption="المدينون"
          columns={columns}
          rows={found.slice(page * size, (page + 1) * size)}
          rowKey={(row) => row.no}
        />
      ) : (
        <EmptyState message="لا يوجد زبون مطابق. جرّب اسمًا أو رقمًا آخر." />
      )}
      <Pagination page={page} size={size} total={found.length} onChange={setPage} />
    </Card>
  )
}

function Buttons() {
  return (
    <Card title="الأزرار والشارات">
      <Row>
        <Button>حفظ</Button>
        <Button variant="secondary">رجوع</Button>
        <Button variant="danger">نعم، أوقفه</Button>
        <Button disabled>غير متاح</Button>
        <Button variant="secondary" disabled>
          غير متاح
        </Button>
        <Button busy>جارٍ الحفظ</Button>
      </Row>
      <Row>
        <Badge tone="warn">متأخر</Badge>
        <Badge tone="warn">خصم</Badge>
        <Badge tone="warn">مدفوعة جزئيًا</Badge>
        <Badge tone="ok">مسددة</Badge>
        <Badge tone="danger">ملغاة</Badge>
      </Row>
    </Card>
  )
}

async function searchDebtors(text: string) {
  const items = debtors.filter((row) => row.name.includes(text))
  return { items, total: items.length }
}

function Fields() {
  const [name, setName] = useState('')
  const [amount, setAmount] = useState('')
  const [phone, setPhone] = useState('')
  const [method, setMethod] = useState('cash')
  const [checked, setChecked] = useState(true)
  const [debtor, setDebtor] = useState<Debtor | null>(null)

  return (
    <Card title="الحقول">
      <div className="grid gap-5 tablet:grid-cols-2">
        <Field
          label="اسم الزبون"
          value={name}
          onChange={setName}
          error={!name && 'اكتب اسم الزبون'}
        />
        <Field
          label="المبلغ المدفوع (د.أ)"
          kind="amount"
          placeholder="0.000"
          hint={`القيمة المحفوظة: ${amount || 'لا يوجد'}. جرّب ١٥٠٫٥`}
          value={amount}
          onChange={setAmount}
        />
        <Field label="رقم الهاتف" kind="phone" value={phone} onChange={setPhone} />
        <Select
          label="طريقة الدفع"
          options={[
            { value: 'cash', label: 'نقدًا' },
            { value: 'cliq', label: 'كليك' },
            { value: 'other', label: 'أخرى' },
          ]}
          value={method}
          onChange={setMethod}
        />
        <Field label="حقل غير متاح" value="لا يمكن تعديله" onChange={() => {}} disabled />
        <Combobox
          label="البحث والاختيار"
          placeholder="جرّب: سارة"
          value={debtor}
          onChange={setDebtor}
          load={searchDebtors}
          itemKey={(row) => row.no}
          itemText={(row) => row.name}
          emptyMessage="لا يوجد زبون مطابق."
          pickHint="اضغط على الزبون لاختياره."
        />
        <Checkbox label="إظهار الموقوفين" checked={checked} onChange={setChecked} />
      </div>
    </Card>
  )
}

function Messages() {
  return (
    <Card title="التنبيهات">
      <div className="flex flex-col gap-4">
        <Alert tone="ok">حُفظت بيانات الزبون.</Alert>
        <Alert tone="warn" title="انتبه">
          سُجلت دفعة <Money amount="50.000" /> لنفس الزبون قبل 3 دقائق.{' '}
          <a href="#payment">عرض الدفعة</a>
        </Alert>
        <Alert tone="danger" title="لا يمكن إلغاء الفاتورة">
          عليها دفعات فعالة.
        </Alert>
      </div>
    </Card>
  )
}

function Confirm() {
  const [reviewing, setReviewing] = useState(false)
  const [saves, setSaves] = useState(0)

  if (!reviewing) {
    return (
      <Card title="خطوة المراجعة">
        <Row>
          <Button onClick={() => setReviewing(true)}>مراجعة الدفعة</Button>
          <p role="status">عدد مرات الحفظ: {saves}</p>
        </Row>
      </Card>
    )
  }
  return (
    <ConfirmStep
      title="تأكد من المبلغ قبل الحفظ"
      confirmLabel="حفظ الدفعة"
      backLabel="تعديل المبلغ"
      onBack={() => setReviewing(false)}
      onConfirm={async () => {
        setSaves((count) => count + 1)
        await new Promise((resolve) => setTimeout(resolve, 800))
        setReviewing(false)
      }}
    >
      <Money amount="50.000" className="text-5xl leading-tight font-bold" />
      <dl className="grid grid-cols-2 gap-3">
        <div>
          <dt className="text-sm text-muted">الرصيد الآن</dt>
          <dd className="text-2xl font-semibold">
            <Money amount="150.000" />
          </dd>
        </div>
        <div>
          <dt className="text-sm text-muted">الرصيد بعد الحفظ</dt>
          <dd className="text-2xl font-semibold">
            <Money amount="100.000" />
          </dd>
        </div>
      </dl>
    </ConfirmStep>
  )
}

function Dialogs() {
  const [open, setOpen] = useState(false)
  return (
    <Card title="النافذة">
      <Button variant="secondary" onClick={() => setOpen(true)}>
        إيقاف الزبون
      </Button>
      <Dialog
        open={open}
        title="إيقاف الزبون"
        closeLabel="لا"
        onClose={() => setOpen(false)}
        actions={
          <Button variant="danger" onClick={() => setOpen(false)}>
            نعم، أوقفه
          </Button>
        }
      >
        <p>متأكد من إيقاف هبة ناصر؟</p>
      </Dialog>
    </Card>
  )
}

function States() {
  return (
    <Card title="حالات الصفحة">
      <LoadingState />
      <EmptyState message="لا يوجد زبائن بعد." action={<Button>زبون جديد</Button>} />
      <ErrorState message="تعذر تحميل البيانات." onRetry={() => {}} />
    </Card>
  )
}

function Row({ children }: { children: ReactNode }) {
  return <div className="mt-4 flex flex-wrap items-center gap-3 first:mt-0">{children}</div>
}
