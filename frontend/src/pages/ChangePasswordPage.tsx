import { useEffect, useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { Link, useLoaderData, useLocation } from 'react-router'
import { checkPassword } from '../account-rules.ts'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Checkbox } from '../components/Checkbox.tsx'
import { Field } from '../components/Field.tsx'
import { AuthLayout } from '../layout/AuthLayout.tsx'
import { useSignOut } from '../layout/use-sign-out.ts'
import { requestedPage, type CurrentUser } from '../session.ts'

const empty = { currentPassword: '', newPassword: '', confirmation: '' }
type FieldName = keyof typeof empty
type Errors = Partial<Record<FieldName, string>>

function check({ currentPassword, newPassword, confirmation }: typeof empty): Errors {
  return {
    currentPassword: currentPassword ? undefined : 'أدخل كلمة السر الحالية',
    newPassword:
      currentPassword && currentPassword === newPassword
        ? 'اختر كلمة سر مختلفة عن الحالية'
        : checkPassword(newPassword),
    confirmation: newPassword === confirmation ? undefined : 'كلمتا السر غير متطابقتين',
  }
}

/** For every signed-in user. One with a temporary password can open no other page. */
export function ChangePasswordPage() {
  const user = useLoaderData<CurrentUser>()
  const nextPage = requestedPage(useLocation().search)
  const [done, setDone] = useState(false)
  return (
    <AuthLayout title="تغيير كلمة السر" subtitle="تظهر أيضًا عند أول دخول بكلمة سر مؤقتة.">
      {done ? (
        <Changed nextPage={nextPage} />
      ) : (
        <div className="flex flex-col gap-5">
          <PasswordForm username={user.username} onChanged={() => setDone(true)} />
          {user.mustChangePassword ? (
            <SignOut />
          ) : (
            <Link to={nextPage} replace className={wayOut}>
              رجوع دون تغيير
            </Link>
          )}
        </div>
      )}
    </AuthLayout>
  )
}

const wayOut =
  'inline-flex min-h-11 min-w-11 cursor-pointer items-center self-start text-green underline hover:text-gold-text underline-offset-5'

function PasswordForm({ username, onChanged }: { username: string; onChanged: () => void }) {
  const form = useRef<HTMLFormElement>(null)
  const saving = useRef(false)
  const [values, setValues] = useState(empty)
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)
  const [visible, setVisible] = useState(false)

  const field = (name: FieldName) => ({
    type: visible ? 'text' : 'password',
    dir: 'ltr',
    autoComplete: name === 'currentPassword' ? 'current-password' : 'new-password',
    autoCapitalize: 'none',
    spellCheck: false,
    value: values[name],
    error: errors[name],
    onChange: (value: string) => {
      setValues((current) => ({ ...current, [name]: value }))
      setErrors((current) => ({
        ...current,
        [name]: undefined,
        // The new password is compared with both of the others
        ...(name === 'currentPassword' && { newPassword: undefined }),
        ...(name === 'newPassword' && { confirmation: undefined }),
      }))
      setFailure('')
    },
  })

  function showErrors(found: Errors) {
    flushSync(() => setErrors(found))
    form.current?.querySelector<HTMLElement>('[aria-invalid]')?.focus()
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second Enter arrives before the state changes
    if (saving.current) return
    setFailure('')
    const found = check(values)
    showErrors(found)
    if (Object.values(found).some(Boolean)) return

    saving.current = true
    setBusy(true)
    try {
      const { currentPassword, newPassword } = values
      await api.post('/api/auth/password', { currentPassword, newPassword })
      onChanged()
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      showErrors(error.errors)
      // Otherwise the message is under its field already
      if (Object.keys(error.errors).length === 0) setFailure(error.message)
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  return (
    <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
      {/* Tells a password manager which account to update */}
      <input hidden readOnly autoComplete="username" value={username} />
      <Field label="كلمة السر الحالية" autoFocus {...field('currentPassword')} />
      <Field label="كلمة السر الجديدة" {...field('newPassword')} />
      <Field label="تأكيد كلمة السر" {...field('confirmation')} />
      <Checkbox
        label="إظهار كلمة السر"
        className="self-start"
        checked={visible}
        onChange={setVisible}
      />
      {failure && <Alert tone="danger">{failure}</Alert>}
      <Button type="submit" busy={busy} className="min-h-13 text-lg">
        حفظ كلمة السر
      </Button>
    </form>
  )
}

/** In place of the way back, which a temporary password does not have. */
function SignOut() {
  const { leave, failure } = useSignOut()
  return (
    <>
      <button type="button" onClick={leave} className={wayOut}>
        خروج
      </button>
      {failure && <Alert tone="danger">{failure}</Alert>}
    </>
  )
}

function Changed({ nextPage }: { nextPage: string }) {
  const message = useRef<HTMLDivElement>(null)

  // The form with the focused button is gone, so move the focus to what replaced it
  useEffect(() => message.current?.focus(), [])

  return (
    <div className="flex flex-col gap-4">
      <div ref={message} tabIndex={-1} role="status" className="outline-none">
        <p className="text-lg font-semibold text-ok">
          تم تغيير كلمة السر، وانتهت جلساتك على الأجهزة الأخرى
        </p>
      </div>
      <Link to={nextPage} replace className={buttonClass('primary', 'min-h-13 text-lg')}>
        متابعة إلى النظام
      </Link>
    </div>
  )
}
