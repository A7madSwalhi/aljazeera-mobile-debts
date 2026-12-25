import { useEffect, useRef, useState, type FormEvent } from 'react'
import { flushSync } from 'react-dom'
import { Link, useNavigate } from 'react-router'
import { checkFullName, checkPassword, checkUsername, normalizeUsername } from '../account-rules.ts'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { buttonClass } from '../components/button-class.ts'
import { Checkbox } from '../components/Checkbox.tsx'
import { Field } from '../components/Field.tsx'
import { AuthLayout } from '../layout/AuthLayout.tsx'

const empty = { fullName: '', username: '', password: '', confirmation: '' }
type FieldName = keyof typeof empty
type Errors = Partial<Record<FieldName, string>>

function check(values: typeof empty): Errors {
  return {
    fullName: checkFullName(values.fullName),
    username: checkUsername(values.username),
    password: checkPassword(values.password),
    confirmation: values.password === values.confirmation ? undefined : 'كلمتا السر غير متطابقتين',
  }
}

/** Creates the first account. The routes open it only while there is none. */
export function SetupPage({ loginPath }: { loginPath: string }) {
  const [done, setDone] = useState(false)
  return (
    <AuthLayout
      title="إعداد النظام لأول مرة"
      subtitle="أنشئ حساب صاحب المحل. تظهر هذه الصفحة مرة واحدة فقط."
    >
      {done ? (
        <Created loginPath={loginPath} />
      ) : (
        <SetupForm loginPath={loginPath} onCreated={() => setDone(true)} />
      )}
    </AuthLayout>
  )
}

function SetupForm({ loginPath, onCreated }: { loginPath: string; onCreated: () => void }) {
  const navigate = useNavigate()
  const form = useRef<HTMLFormElement>(null)
  const saving = useRef(false)
  const [values, setValues] = useState(empty)
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)
  const [visible, setVisible] = useState(false)

  const field = (name: FieldName) => ({
    value: values[name],
    error: errors[name],
    onChange: (value: string) => {
      setValues((current) => ({ ...current, [name]: value }))
      setErrors((current) => ({
        ...current,
        [name]: undefined,
        // Typing in either password field may make them equal
        ...(name === 'password' && { confirmation: undefined }),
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
      await api.post('/api/setup', {
        fullName: values.fullName.trim(),
        username: normalizeUsername(values.username),
        password: values.password,
      })
      onCreated()
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.code === 'SETUP_DONE') {
        await navigate(loginPath, { replace: true })
        return
      }
      setFailure(error.message)
      showErrors(error.errors)
    } finally {
      saving.current = false
      setBusy(false)
    }
  }

  const passwordProps = {
    type: visible ? 'text' : 'password',
    dir: 'ltr',
    autoComplete: 'new-password',
    autoCapitalize: 'none',
    spellCheck: false,
  }

  return (
    <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
      <Field label="الاسم" {...field('fullName')} />
      <Field
        label="اسم المستخدم بالإنجليزية"
        dir="ltr"
        autoComplete="username"
        autoCapitalize="none"
        spellCheck={false}
        {...field('username')}
      />
      <Field label="كلمة السر" {...passwordProps} {...field('password')} />
      <Field label="تأكيد كلمة السر" {...passwordProps} {...field('confirmation')} />
      <Checkbox
        label="إظهار كلمة السر"
        className="self-start"
        checked={visible}
        onChange={setVisible}
      />
      {failure && <Alert tone="danger">{failure}</Alert>}
      <Button type="submit" busy={busy} className="min-h-13 text-lg">
        إنشاء الحساب
      </Button>
    </form>
  )
}

function Created({ loginPath }: { loginPath: string }) {
  const message = useRef<HTMLDivElement>(null)

  // The form with the focused button is gone, so move the focus to what replaced it
  useEffect(() => message.current?.focus(), [])

  return (
    <div className="flex flex-col gap-4">
      <div ref={message} tabIndex={-1} role="status" className="outline-none">
        <p className="text-lg font-semibold text-ok">تم إنشاء الحساب بصلاحية كاملة</p>
      </div>
      <Link to={loginPath} className={buttonClass('primary', 'min-h-13 text-lg')}>
        تسجيل الدخول
      </Link>
    </div>
  )
}
