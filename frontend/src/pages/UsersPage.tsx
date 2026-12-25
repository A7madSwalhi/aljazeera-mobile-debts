import { useEffect, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { useRevalidator } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Dialog } from '../components/Dialog.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { roleNames } from '../permissions.ts'
import { countSections, permissionSections } from './user-permissions.ts'
import { UserForm, type User } from './UserForm.tsx'

type Message = { tone: 'ok' | 'warn'; text: string }

/** The accounts and what each may do. Only for ADMIN. */
export function UsersPage({ title }: { title: string }) {
  const { users, failure, reload } = useUsers()
  const { revalidate } = useRevalidator()
  const [editing, setEditing] = useState<User | 'new' | null>(null)
  const [stopping, setStopping] = useState<User | null>(null)
  const [message, setMessage] = useState<Message | null>(null)
  const messageBox = useRef<HTMLDivElement>(null)
  const addButton = useRef<HTMLButtonElement>(null)
  const changing = useRef(false)

  function open(user: User | 'new') {
    setMessage(null)
    setEditing(user)
  }

  function close() {
    // The focused button disappears with the form
    flushSync(() => setEditing(null))
    addButton.current?.focus()
  }

  /** At the top of the page, so the focus also brings it into view. */
  function show(next: Message) {
    flushSync(() => setMessage(next))
    messageBox.current?.focus()
  }

  function changed(text: string) {
    show({ tone: 'ok', text })
    reload()
    // The menu shows the signed-in user, who may be the one that changed
    void revalidate()
  }

  async function toggle(user: User) {
    // A ref, because a double click arrives before the state changes
    if (changing.current) return
    changing.current = true
    try {
      await api.post(`/api/users/${user.id}/status`, { active: !user.active })
      changed(`${user.active ? 'أُوقف' : 'فُعّل'} حساب ${user.fullName}`)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      show({ tone: 'warn', text: error.message })
    } finally {
      changing.current = false
    }
  }

  function stop() {
    if (!stopping) return
    // Closed first: the dialog gives the focus back, then the message takes it
    flushSync(() => setStopping(null))
    void toggle(stopping)
  }

  return (
    <Page
      title={title}
      action={
        !editing && (
          <Button ref={addButton} onClick={() => open('new')}>
            إضافة مستخدم
          </Button>
        )
      }
    >
      {message && (
        <div ref={messageBox} tabIndex={-1} className="outline-none">
          <Alert tone={message.tone}>{message.text}</Alert>
        </div>
      )}
      {editing && (
        <UserForm
          key={editing === 'new' ? 'new' : editing.id}
          user={editing === 'new' ? undefined : editing}
          onClose={close}
          onSaved={(fullName) => {
            setEditing(null)
            changed(`${editing === 'new' ? 'أُضيف' : 'حُفظ'} حساب ${fullName}`)
          }}
        />
      )}
      <Card flush>
        {failure ? (
          <ErrorState message={failure} onRetry={reload} />
        ) : users ? (
          <UserTable
            users={users}
            onEdit={open}
            onToggle={(user) => (user.active ? setStopping(user) : void toggle(user))}
          />
        ) : (
          <LoadingState />
        )}
      </Card>
      <Dialog
        open={stopping !== null}
        title={`متأكد من إيقاف حساب ${stopping?.fullName}؟`}
        closeLabel="لا"
        onClose={() => setStopping(null)}
        actions={
          <Button variant="danger" onClick={stop}>
            نعم، أوقفه
          </Button>
        }
      >
        <p>يخرج من النظام فورًا، ولا يستطيع الدخول حتى تفعّل حسابه من جديد.</p>
      </Dialog>
    </Page>
  )
}

function useUsers() {
  const [users, setUsers] = useState<User[] | null>(null)
  const [failure, setFailure] = useState('')
  const [version, setVersion] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api.get<User[]>('/api/users', request.signal).then(
      (list) => {
        setUsers(list)
        setFailure('')
      },
      (error: unknown) => {
        if (request.signal.aborted) return
        setFailure(error instanceof ApiError ? error.message : String(error))
      },
    )
    // A newer list is on its way, or the page is closed
    return () => request.abort()
  }, [version])

  return { users, failure, reload: () => setVersion((current) => current + 1) }
}

function describePermissions({ role, permissions }: User) {
  switch (role) {
    case 'ADMIN':
      return 'كل الأقسام'
    case 'VIEWER':
      return 'مشاهدة كل الأقسام'
    case 'CUSTOM':
      return `${countSections(permissions)} من ${permissionSections.length} أقسام`
  }
}

const rowButton = 'min-h-11! px-3.5! text-[15px]! font-normal! whitespace-nowrap'

const columns: LedgerColumn<User>[] = [
  {
    key: 'user',
    header: 'المستخدم',
    rowHeader: true,
    className: 'tablet:w-[24%]',
    cell: ({ fullName, username }) => (
      <div className="min-w-0 text-start wrap-anywhere">
        <div>{fullName}</div>
        <bdi className="text-sm font-normal text-muted">{username}</bdi>
      </div>
    ),
  },
  { key: 'role', header: 'نوع الحساب', cell: ({ role }) => roleNames[role] },
  { key: 'permissions', header: 'الصلاحيات', cell: describePermissions },
  {
    key: 'status',
    header: 'الحالة',
    cell: ({ active }) => (
      <span
        className={`inline-flex items-center gap-2 font-semibold whitespace-nowrap ${active ? 'text-ok' : 'text-warn'}`}
      >
        <span aria-hidden="true" className="size-2 rounded-full bg-current" />
        {active ? 'فعال' : 'موقوف'}
      </span>
    ),
  },
]

type UserTableProps = {
  users: User[]
  onEdit: (user: User) => void
  onToggle: (user: User) => void
}

function UserTable({ users, onEdit, onToggle }: UserTableProps) {
  const actions: LedgerColumn<User> = {
    key: 'actions',
    header: 'الإجراء',
    cell: (user) => (
      <div className="flex gap-2">
        <Button
          variant="secondary"
          className={rowButton}
          aria-label={`تعديل ${user.fullName}`}
          onClick={() => onEdit(user)}
        >
          تعديل
        </Button>
        <Button
          variant="secondary"
          className={rowButton}
          aria-label={`${user.active ? 'إيقاف' : 'تفعيل'} ${user.fullName}`}
          onClick={() => onToggle(user)}
        >
          {user.active ? 'إيقاف' : 'تفعيل'}
        </Button>
      </div>
    ),
  }
  return (
    <LedgerTable
      caption="المستخدمون"
      columns={[...columns, actions]}
      rows={users}
      rowKey={(user) => user.id}
    />
  )
}
