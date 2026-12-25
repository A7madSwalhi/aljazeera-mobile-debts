import { useEffect, useRef, useState, type FormEvent } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Checkbox } from '../components/Checkbox.tsx'
import { Field } from '../components/Field.tsx'
import { AuthLayout } from '../layout/AuthLayout.tsx'
import { hasSessionEnded, requestedPage } from '../session.ts'

/** Shorter than the lock, which may have started long ago. Only the server knows when it ends. */
const LOCKED_BUTTON_TIME = 60 * 1000

export function LoginPage() {
  const navigate = useNavigate()
  const { search } = useLocation()
  const form = useRef<HTMLFormElement>(null)
  const sending = useRef(false)
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [visible, setVisible] = useState(false)
  const [failure, setFailure] = useState('')
  const [locked, setLocked] = useState(false)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!locked) return
    const timer = setTimeout(() => setLocked(false), LOCKED_BUTTON_TIME)
    return () => clearTimeout(timer)
  }, [locked])

  /** Typing also opens a locked form: the next try may be for another account. */
  const typeInto = (set: (value: string) => void) => (value: string) => {
    set(value)
    setFailure('')
    setLocked(false)
  }

  const focus = (name: 'username' | 'password') =>
    form.current?.querySelector<HTMLElement>(`[name=${name}]`)?.focus()

  async function submit(event: FormEvent) {
    event.preventDefault()
    // A ref, because a second Enter arrives before the state changes
    if (sending.current) return
    if (!username.trim() || !password) {
      setFailure('أدخل اسم المستخدم وكلمة السر')
      focus(username.trim() ? 'password' : 'username')
      return
    }

    sending.current = true
    setBusy(true)
    setFailure('')
    try {
      await api.post('/api/auth/login', { username, password })
      await navigate(requestedPage(search), { replace: true })
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      setFailure(error.message)
      if (error.code === 'ACCOUNT_LOCKED') {
        setLocked(true)
        // The button is about to be disabled, which would drop the focus
        focus('username')
      }
    } finally {
      sending.current = false
      setBusy(false)
    }
  }

  return (
    <AuthLayout title="تسجيل الدخول" subtitle="أدخل حسابك للوصول إلى النظام.">
      {hasSessionEnded() && <Alert tone="warn">انتهت الجلسة. سجّل الدخول مرة أخرى.</Alert>}
      <form ref={form} noValidate onSubmit={submit} className="flex flex-col gap-5">
        <Field
          label="اسم المستخدم"
          name="username"
          dir="ltr"
          autoComplete="username"
          autoCapitalize="none"
          spellCheck={false}
          autoFocus
          value={username}
          onChange={typeInto(setUsername)}
        />
        <Field
          label="كلمة السر"
          name="password"
          type={visible ? 'text' : 'password'}
          dir="ltr"
          autoComplete="current-password"
          autoCapitalize="none"
          spellCheck={false}
          value={password}
          onChange={typeInto(setPassword)}
        />
        <Checkbox
          label="إظهار كلمة السر"
          className="self-start"
          checked={visible}
          onChange={setVisible}
        />
        {failure && (
          <p role="alert" className="font-semibold text-danger">
            {failure}
          </p>
        )}
        <Button type="submit" busy={busy} disabled={locked} className="min-h-13 text-lg">
          دخول
        </Button>
        <p className="text-muted">نسيت كلمة السر؟ اطلب من صاحب الصلاحية الكاملة إعادة تعيينها.</p>
      </form>
    </AuthLayout>
  )
}
