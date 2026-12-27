import { useId, useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { checkFullName, checkPassword, checkUsername, normalizeUsername } from '../account-rules.ts'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Checkbox } from '../components/Checkbox.tsx'
import { Field } from '../components/Field.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { roleNames } from '../permissions.ts'
import type { CurrentUser } from '../session.ts'
import { EditConflict, type Difference } from './EditConflict.tsx'
import {
  actionNames,
  permissionSections,
  setPermission,
  type Action,
  type PermissionSection,
} from './user-permissions.ts'

type Role = CurrentUser['role']

/** A line of GET /api/users. */
export type User = {
  id: number
  username: string
  fullName: string
  role: Role
  active: boolean
  /** Only for CUSTOM, such as CUSTOMERS:view. */
  permissions: string[]
  /** Sent back with an edit, so that the server notices one that was saved since. */
  updatedAt: string
}

/** What the form edits, as saved now, with a refused edit. */
type Current = Pick<User, 'fullName' | 'username' | 'role' | 'permissions' | 'updatedAt'>

const roles: { role: Role; help: string }[] = [
  { role: 'ADMIN', help: 'يقدر على كل شيء، ومنها المستخدمون والإعدادات.' },
  { role: 'VIEWER', help: 'يشاهد كل الأقسام ولا يغيّر شيئًا.' },
  { role: 'CUSTOM', help: 'حدد ما يستطيع فعله في كل قسم. الإضافة والتعديل يشملان المشاهدة.' },
]

type FieldName = 'fullName' | 'username' | 'password'
type Errors = Partial<Record<FieldName, string>>

type UserFormProps = {
  /** Undefined for a new user. */
  user?: User
  onSaved: (fullName: string) => void
  onClose: () => void
}

export function UserForm({ user, onSaved, onClose }: UserFormProps) {
  const form = useRef<HTMLFormElement>(null)
  const conflictBox = useRef<HTMLDivElement>(null)
  const saving = useRef(false)
  const helpId = useId()
  const [values, setValues] = useState({
    fullName: user?.fullName ?? '',
    username: user?.username ?? '',
    password: '',
  })
  const [role, setRole] = useState<Role>(user?.role ?? 'VIEWER')
  const [permissions, setPermissions] = useState<string[]>(user?.permissions ?? [])
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  /** Someone else saved first. Saving again replaces what is shown, and nothing newer. */
  const [conflict, setConflict] = useState<{ text: string; current: Current } | null>(null)
  const [busy, setBusy] = useState(false)

  const field = (name: FieldName) => ({
    className: 'flex-[1_1_240px]',
    value: values[name],
    error: errors[name],
    onChange: (value: string) => {
      setValues((current) => ({ ...current, [name]: value }))
      setErrors((current) => ({ ...current, [name]: undefined }))
      setFailure('')
    },
  })

  function takeCurrent({ fullName, username, role, permissions }: Current) {
    flushSync(() => {
      setValues({ fullName, username, password: '' })
      setRole(role)
      setPermissions(permissions)
      setErrors({})
      setFailure('')
    })
    // The button that was pressed may be far from the fields
    form.current?.querySelector('input')?.focus()
  }

  function showErrors(found: Errors) {
    flushSync(() => setErrors(found))
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second Enter arrives before the state changes
    if (saving.current) return
    const found: Errors = {
      fullName: checkFullName(values.fullName),
      username: checkUsername(values.username),
      password: user && !values.password ? undefined : checkPassword(values.password),
    }
    const nothingChosen = role === 'CUSTOM' && permissions.length === 0
    setFailure(nothingChosen ? 'اختر صلاحية واحدة على الأقل' : '')
    showErrors(found)
    if (nothingChosen || Object.values(found).some(Boolean)) return

    const fullName = values.fullName.trim()
    const body = {
      fullName,
      username: normalizeUsername(values.username),
      password: values.password || null,
      role,
      permissions: role === 'CUSTOM' ? permissions : [],
    }
    saving.current = true
    setBusy(true)
    try {
      await (user
        ? api.put(`/api/users/${user.id}`, {
            ...body,
            updatedAt: (conflict?.current ?? user).updatedAt,
          })
        : api.post('/api/users', body))
      onSaved(fullName)
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.code === 'USER_CHANGED') {
        const current = error.data.current as Current
        flushSync(() => setConflict({ text: error.message, current }))
        // Away from the field and the button, so that a second Enter cannot accept it unread
        conflictBox.current?.focus()
        return
      }
      showErrors(error.errors)
      // The message of a field is under it already
      if (!Object.keys(error.errors).some((name) => name in values)) {
        setFailure(Object.values(error.errors)[0] ?? error.message)
      }
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return (
    <Card title={user ? `تعديل حساب ${user.fullName}` : 'مستخدم جديد'}>
      <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
        <div className="flex flex-wrap gap-5">
          <Field label="الاسم" autoFocus {...field('fullName')} />
          <Field
            label="اسم المستخدم"
            dir="ltr"
            autoCapitalize="none"
            spellCheck={false}
            {...field('username')}
          />
          <Field
            label={user ? 'كلمة سر جديدة (اختياري)' : 'كلمة السر'}
            hint="مؤقتة، ويغيّرها المستخدم عند أول دخول"
            type="password"
            dir="ltr"
            // Not the password of whoever is signed in
            autoComplete="new-password"
            {...field('password')}
          />
        </div>
        <fieldset aria-describedby={helpId}>
          <legend className="mb-1 font-semibold">نوع الحساب</legend>
          <div className="flex flex-wrap gap-x-7 gap-y-1">
            {roles.map((choice) => (
              <label
                key={choice.role}
                className="inline-flex min-h-11 cursor-pointer items-center gap-2.5"
              >
                <input
                  type="radio"
                  name="role"
                  className="size-5 flex-none accent-green"
                  checked={role === choice.role}
                  onChange={() => {
                    setRole(choice.role)
                    setFailure('')
                  }}
                />
                {roleNames[choice.role]}
              </label>
            ))}
          </div>
          <p id={helpId} className="mt-1 text-muted">
            {roles.find((choice) => choice.role === role)?.help}
          </p>
        </fieldset>
        {role === 'CUSTOM' && (
          <PermissionTable
            permissions={permissions}
            onChange={(next) => {
              setPermissions(next)
              setFailure('')
            }}
          />
        )}
        {conflict && (
          <EditConflict
            ref={conflictBox}
            message={conflict.text}
            differences={differences(conflict.current, { ...values, role, permissions })}
            onTakeCurrent={() => takeCurrent(conflict.current)}
          />
        )}
        {failure && <Alert tone="danger">{failure}</Alert>}
        <div className="flex flex-wrap gap-3">
          <Button
            type="submit"
            busy={busy}
            onClick={(event) => {
              // The second half of a double click may arrive after the refusal, and would accept it
              if (event.detail > 1) event.preventDefault()
            }}
          >
            {conflict ? 'حفظ ما في النموذج' : 'حفظ المستخدم'}
          </Button>
          <Button variant="secondary" busy={busy} onClick={onClose}>
            رجوع
          </Button>
        </div>
      </form>
    </Card>
  )
}

function differences(
  current: Current,
  typed: Pick<User, 'fullName' | 'username' | 'role' | 'permissions'>,
): Difference[] {
  const found: Difference[] = []
  const name = typed.fullName.trim()
  const username = normalizeUsername(typed.username)
  if (name !== current.fullName)
    found.push({
      label: 'الاسم',
      current: <bdi>{current.fullName}</bdi>,
      typed: name && <bdi>{name}</bdi>,
    })
  if (username !== current.username)
    found.push({
      label: 'اسم المستخدم',
      current: <bdi>{current.username}</bdi>,
      typed: username && <bdi>{username}</bdi>,
    })
  if (typed.role !== current.role)
    found.push({
      label: 'نوع الحساب',
      current: roleNames[current.role],
      typed: roleNames[typed.role],
    })
  // The other roles have no choices to compare
  if (typed.role === 'CUSTOM' && current.role === 'CUSTOM')
    for (const section of permissionSections) {
      const saved = describeActions(section, current.permissions)
      const chosen = describeActions(section, typed.permissions)
      if (saved !== chosen)
        found.push({ label: `صلاحيات ${section.name}`, current: saved, typed: chosen })
    }
  return found
}

function describeActions({ resource, actions }: PermissionSection, permissions: string[]) {
  const given = actions.filter((action) => permissions.includes(`${resource}:${action}`))
  return given.map((action) => actionNames[action]).join(' و') || 'لا شيء'
}

type PermissionTableProps = {
  permissions: string[]
  onChange: (permissions: string[]) => void
}

function PermissionTable({ permissions, onChange }: PermissionTableProps) {
  const column = (action: Action): LedgerColumn<PermissionSection> => ({
    key: action,
    header: actionNames[action],
    className: 'tablet:w-[18%]',
    cell: ({ resource, name, actions }) =>
      actions.includes(action) ? (
        <Checkbox
          label={`${actionNames[action]} ${name}`}
          hideLabel
          checked={permissions.includes(`${resource}:${action}`)}
          onChange={(on) => onChange(setPermission(permissions, resource, action, on))}
        />
      ) : (
        <span className="text-muted">غير متاح</span>
      ),
  })

  return (
    <div className="border border-line">
      <LedgerTable
        caption="صلاحيات كل قسم"
        columns={[
          {
            key: 'section',
            header: 'القسم',
            rowHeader: true,
            cell: ({ name, help }) => (
              <>
                <div>{name}</div>
                {help && <div className="text-sm font-normal text-muted">{help}</div>}
              </>
            ),
          },
          column('view'),
          column('create'),
          column('edit'),
        ]}
        rows={permissionSections}
        rowKey={(section) => section.resource}
      />
    </div>
  )
}
