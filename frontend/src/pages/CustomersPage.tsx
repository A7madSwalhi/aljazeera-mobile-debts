import { useEffect, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { ActiveStatus } from '../components/ActiveStatus.tsx'
import { Alert } from '../components/Alert.tsx'
import { rowButton } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Field } from '../components/Field.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { Money } from '../components/Money.tsx'
import { Pagination } from '../components/Pagination.tsx'
import { Phone } from '../components/Phone.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { usePermission } from '../permissions.ts'
import { formatDate } from '../shop-date.ts'
import { CustomerForm, type Customer } from './CustomerForm.tsx'
import { OldDebtForm } from './OldDebtForm.tsx'

/** After the last key, so that a word is one request. */
const SEARCH_DELAY = 300

/** Finding, adding, editing and deactivating customers. */
export function CustomersPage({ title }: { title: string }) {
  const canAdd = usePermission('CUSTOMERS:create')
  const canEdit = usePermission('CUSTOMERS:edit')
  const isAdmin = usePermission('ADMIN')
  const { list, failure, search, reload } = useCustomers()
  const [text, setText] = useState('')
  const [editing, setEditing] = useState<Customer | 'new' | null>(null)
  /** The customer whose old debt is being typed. Moves to the account page with S-30. */
  const [debtor, setDebtor] = useState<Customer | null>(null)
  const [message, setMessage] = useState('')
  const messageBox = useRef<HTMLDivElement>(null)
  const addButton = useRef<HTMLButtonElement>(null)
  const opener = useRef<Element | null>(null)
  const table = useRef<HTMLDivElement>(null)
  const typing = useRef<ReturnType<typeof setTimeout>>(undefined)

  useEffect(() => () => clearTimeout(typing.current), [])

  function type(value: string) {
    setText(value)
    clearTimeout(typing.current)
    typing.current = setTimeout(() => search(value, 0), SEARCH_DELAY)
  }

  function open(customer: Customer | 'new') {
    opener.current = document.activeElement
    setMessage('')
    setDebtor(null)
    setEditing(customer)
  }

  function openOldDebt(customer: Customer) {
    opener.current = document.activeElement
    setMessage('')
    setEditing(null)
    setDebtor(customer)
  }

  function close() {
    flushSync(() => {
      setEditing(null)
      setDebtor(null)
    })
    // A save whose answer was lost shows in the list
    reload()
    // The add button was replaced by the form, and the button of a row is still there
    const back = opener.current?.isConnected ? opener.current : addButton.current
    if (back instanceof HTMLElement) back.focus()
  }

  /** Closes the form. The message is at the top, so the focus also brings it into view. */
  function done(text: string) {
    flushSync(() => {
      setMessage(text)
      setEditing(null)
      setDebtor(null)
    })
    messageBox.current?.focus()
  }

  function saved({ fullName }: Pick<Customer, 'fullName'>) {
    done(`${editing === 'new' ? 'أُضيف' : 'حُفظ تعديل'} ${fullName}`)
    clearTimeout(typing.current)
    setText('')
    search('', 0)
  }

  /** The list stays on the same search and page, and shows the new status. */
  function statusChanged({ active, fullName }: Customer) {
    done(`${active ? 'أُوقف' : 'فُعّل'} ${fullName}`)
    reload()
  }

  /** As after a change of status: the next debt of the notebook may be a line below. */
  function oldDebtSaved({ fullName }: Customer, debt: { amount: string; date: string }) {
    done(
      `أُضيف دين قديم بقيمة ${debt.amount} د.أ بتاريخ ${formatDate(debt.date)} إلى حساب ${fullName}`,
    )
    reload()
  }

  function openPage(page: number) {
    if (!list) return
    search(list.q, page)
    // The buttons are under the list, and the next page is read from its top
    table.current?.scrollIntoView({ block: 'start' })
  }

  return (
    <Page
      title={title}
      action={
        canAdd &&
        !editing &&
        !debtor && (
          <Button ref={addButton} onClick={() => open('new')}>
            إضافة زبون
          </Button>
        )
      }
    >
      {message && (
        <div ref={messageBox} tabIndex={-1} className="outline-none">
          <Alert tone="ok">{message}</Alert>
        </div>
      )}
      {editing && (
        <CustomerForm
          key={editing === 'new' ? 'new' : editing.id}
          customer={editing === 'new' ? undefined : editing}
          withOldDebt={isAdmin}
          onClose={close}
          onSaved={saved}
          onStatusChanged={() => editing !== 'new' && statusChanged(editing)}
          onStatusRefused={reload}
        />
      )}
      {debtor && (
        <OldDebtForm
          key={debtor.id}
          customer={debtor}
          onClose={close}
          onSaved={(debt) => oldDebtSaved(debtor, debt)}
        />
      )}
      <Card flush>
        <div className="border-b border-line px-5 py-4">
          <Field
            label="بحث في الزبائن"
            hideLabel
            type="search"
            placeholder="ابحث بالاسم أو رقم الهاتف"
            value={text}
            onChange={type}
          />
        </div>
        <p role="status" className="sr-only">
          {/* With more pages, the pagination says it */}
          {list && list.total <= list.size && `عدد النتائج: ${list.total}`}
        </p>
        <div ref={table}>
          {failure ? (
            <ErrorState message={failure} onRetry={reload} />
          ) : !list ? (
            <LoadingState />
          ) : (
            <>
              {list.items.length > 0 ? (
                <CustomerTable
                  customers={list.items}
                  onEdit={canEdit ? open : undefined}
                  onAddOldDebt={isAdmin ? openOldDebt : undefined}
                />
              ) : (
                <EmptyState
                  message={list.q.trim() ? 'لا يوجد زبون مطابق.' : 'لا يوجد زبائن بعد.'}
                />
              )}
              {list.total > list.size && (
                <Pagination
                  page={list.page}
                  size={list.size}
                  total={list.total}
                  onChange={openPage}
                />
              )}
            </>
          )}
        </div>
      </Card>
    </Page>
  )
}

type CustomerList = {
  items: Customer[]
  page: number
  size: number
  total: number
  /** The search that this list answers. */
  q: string
}

function useCustomers() {
  const [list, setList] = useState<CustomerList | null>(null)
  const [failure, setFailure] = useState('')
  const [query, setQuery] = useState({ q: '', page: 0 })

  useEffect(() => {
    const request = new AbortController()
    const { q, page } = query
    const parameters = new URLSearchParams({ q, page: String(page) })
    api.get<Omit<CustomerList, 'q'>>(`/api/customers?${parameters}`, request.signal).then(
      (answer) => {
        setList({ ...answer, q })
        setFailure('')
      },
      (error: unknown) => {
        if (request.signal.aborted) return
        setFailure(error instanceof ApiError ? error.message : String(error))
      },
    )
    // A newer list is on its way, or the page is closed
    return () => request.abort()
  }, [query])

  return {
    list,
    failure,
    search: (q: string, page: number) => setQuery({ q, page }),
    reload: () => setQuery((current) => ({ ...current })),
  }
}

const columns: LedgerColumn<Customer>[] = [
  {
    key: 'customer',
    header: 'الزبون',
    rowHeader: true,
    className: 'tablet:w-[26%]',
    cell: ({ fullName, address }) => (
      <div className="min-w-0 text-start wrap-anywhere">
        <div>{fullName}</div>
        {address && <div className="text-sm font-normal text-muted">{address}</div>}
      </div>
    ),
  },
  { key: 'phone', header: 'الهاتف', cell: ({ phone }) => <Phone number={phone} /> },
  {
    key: 'invoices',
    header: 'عدد الفواتير',
    cell: ({ invoiceCount }) => <span className="tabular-nums">{invoiceCount}</span>,
  },
  {
    key: 'remaining',
    header: 'المتبقي (د.أ)',
    cell: ({ remaining }) => <Money amount={remaining} currency={false} className="font-bold" />,
  },
  { key: 'status', header: 'الحالة', cell: ({ active }) => <ActiveStatus active={active} /> },
]

type CustomerTableProps = {
  customers: Customer[]
  /** Undefined for a user who may not edit: the column is then left out. */
  onEdit?: (customer: Customer) => void
  /** Undefined for everyone but an ADMIN, who may also edit. */
  onAddOldDebt?: (customer: Customer) => void
}

function CustomerTable({ customers, onEdit, onAddOldDebt }: CustomerTableProps) {
  const actions: LedgerColumn<Customer> = {
    key: 'actions',
    header: 'الإجراء',
    cell: (customer) => (
      <div className="flex flex-wrap gap-2">
        <Button
          variant="secondary"
          className={rowButton}
          aria-label={`تعديل ${customer.fullName}`}
          onClick={() => onEdit?.(customer)}
        >
          تعديل
        </Button>
        {onAddOldDebt && (
          <Button
            variant="secondary"
            className={rowButton}
            aria-label={`دين قديم على ${customer.fullName}`}
            onClick={() => onAddOldDebt(customer)}
          >
            دين قديم
          </Button>
        )}
      </div>
    ),
  }
  return (
    <LedgerTable
      caption="الزبائن"
      columns={onEdit ? [...columns, actions] : columns}
      rows={customers}
      rowKey={(customer) => customer.id}
    />
  )
}
