import { useCallback, useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { describeProblem, type DriveProblem } from '../backups.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { Card } from '../components/Card.tsx'
import { Checkbox } from '../components/Checkbox.tsx'
import { Dialog } from '../components/Dialog.tsx'
import { Fact } from '../components/Fact.tsx'
import { Field } from '../components/Field.tsx'
import { ErrorState, LoadingState } from '../components/states.tsx'
import { formatMoment } from '../shop-date.ts'

/** The answer of every request to /api/google-drive. */
export type GoogleDrive = {
  state: 'NONE' | 'CODE' | 'PASSWORD' | 'CONNECTED'
  account: string | null
  connectedAt: string | null
  uploadedAt: string | null
  /** When the newest copy in Drive was made. */
  uploadedBackupAt: string | null
  uploading: boolean
  problem: DriveProblem | null
  /** Why the last upload failed, in Arabic. */
  failure: string | null
  code: { userCode: string; address: string; expiresAt: string } | null
  /** Only in the one answer that made it. */
  password: string | null
}

type Run = (work: () => Promise<GoogleDrive>, done?: (drive: GoogleDrive) => string) => void

/** The copies outside the shop (FR-25). */
export function GoogleDriveCard({ onDone }: { onDone: (message: string) => void }) {
  const { drive, failure, setDrive, reload } = useGoogleDrive()
  const working = useRef(false)
  const [busy, setBusy] = useState(false)
  const [refusal, setRefusal] = useState<ApiError | null>(null)
  /** Another client ID, after Google refused the saved one. */
  const [another, setAnother] = useState(false)
  const card = useRef<HTMLDivElement>(null)

  /** One thing at a time. The answer is always the whole card. */
  const run: Run = async (work, done) => {
    if (working.current) return
    working.current = true
    setBusy(true)
    setRefusal(null)
    onDone('')
    try {
      const answer = await work()
      const next = answer.state !== drive?.state
      flushSync(() => {
        setDrive(answer)
        setAnother(false)
      })
      const message = done?.(answer)
      if (message) onDone(message)
      // The button that was pressed is gone
      else if (next) card.current?.focus()
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      setRefusal(error)
      if (error.code === 'GOOGLE_CLIENT_REFUSED') setAnother(true)
      if (error.status !== 422) reload()
    } finally {
      working.current = false
      setBusy(false)
    }
  }

  const problem =
    drive && describeProblem({ problem: drive.problem, reason: null, lastSuccessAt: null })
  const steps = { run, busy }

  return (
    <Card title="Google Drive">
      <div ref={card} tabIndex={-1} className="flex flex-col gap-5 outline-none">
        <p role="status" className={busy ? 'text-muted' : 'sr-only'}>
          {busy && 'لحظات، لا تغلق الصفحة…'}
        </p>
        {refusal && refusal.status !== 422 && <Alert tone="danger">{refusal.message}</Alert>}
        {problem && !refusal && <Alert tone="warn">{problem}</Alert>}
        {failure ? (
          <ErrorState message={failure} onRetry={reload} />
        ) : !drive ? (
          <LoadingState />
        ) : drive.state === 'CODE' && drive.code ? (
          <CodeStep {...steps} code={drive.code} />
        ) : drive.state === 'PASSWORD' ? (
          <PasswordStep {...steps} password={drive.password} />
        ) : drive.state === 'CONNECTED' && !another ? (
          <Connected {...steps} drive={drive} />
        ) : (
          <ClientForm
            {...steps}
            errors={refusal?.errors ?? {}}
            onEdit={() => setRefusal(null)}
            onCancel={drive.state === 'CONNECTED' ? () => setAnother(false) : undefined}
          />
        )}
      </div>
    </Card>
  )
}

type StepProps = { run: Run; busy: boolean }

const cancel = () => api.delete<GoogleDrive>('/api/google-drive/connection')

function Buttons({ children }: { children: ReactNode }) {
  return <div className="flex flex-wrap gap-3">{children}</div>
}

function ClientForm({
  run,
  busy,
  errors,
  onEdit,
  onCancel,
}: StepProps & {
  errors: Record<string, string>
  onEdit: () => void
  onCancel?: () => void
}) {
  const [clientId, setClientId] = useState('')
  const [clientSecret, setClientSecret] = useState('')

  function submit(event: FormEvent) {
    event.preventDefault()
    run(() => api.post('/api/google-drive/connection', { clientId, clientSecret }))
  }

  return (
    <form noValidate onSubmit={submit} className="flex flex-col gap-5">
      <p>
        بعد الربط تُشفّر كل نسخة تلقائية وتُرفع وحدها إلى حسابك، فلا تضيع إذا تلف جهاز المحل. يرى
        النظام الملفات التي يرفعها هو فقط، وليس باقي ملفاتك.
      </p>
      <p className="text-muted">
        تحتاج أولًا Client ID مجانيًا من Google. خطواته في دليل النسخ إلى Google Drive المرفق مع
        النظام.
      </p>
      <div className="grid gap-5 desktop:grid-cols-2">
        <Field
          label="Client ID"
          dir="ltr"
          spellCheck={false}
          value={clientId}
          error={errors.clientId}
          onChange={(value) => {
            setClientId(value)
            onEdit()
          }}
        />
        <Field
          label="Client secret"
          type="password"
          dir="ltr"
          // Not the password of the user, which the browser would offer here
          autoComplete="new-password"
          value={clientSecret}
          error={errors.clientSecret}
          onChange={(value) => {
            setClientSecret(value)
            onEdit()
          }}
        />
      </div>
      <Buttons>
        <Button type="submit" busy={busy}>
          ربط مع Google Drive
        </Button>
        {onCancel && (
          <Button variant="secondary" onClick={onCancel}>
            رجوع
          </Button>
        )}
      </Buttons>
    </form>
  )
}

/** As people type it. */
function shortAddress(address: string) {
  const { host, pathname } = new URL(address)
  return host + pathname
}

function CodeStep({ run, busy, code }: StepProps & { code: NonNullable<GoogleDrive['code']> }) {
  const [waiting, setWaiting] = useState(false)
  return (
    <>
      <ol className="flex list-decimal flex-col gap-4 ps-5">
        <li>
          من هذا الجهاز أو من موبايلك، افتح{' '}
          <a
            href={code.address}
            target="_blank"
            rel="noreferrer"
            dir="ltr"
            className="inline-flex min-h-11 items-center break-all"
          >
            {shortAddress(code.address)}
          </a>
        </li>
        <li>
          اكتب هذا الرمز:
          <strong dir="ltr" className="mt-2 block text-end text-[28px] tracking-wider select-all">
            {code.userCode}
          </strong>
        </li>
        <li>اختر حسابك واضغط موافقة، ثم ارجع إلى هنا.</li>
      </ol>
      <p className="text-muted">الرمز صالح حتى {formatMoment(code.expiresAt)}.</p>
      {waiting && !busy && (
        <Alert tone="warn">لم تصل موافقتك بعد. أكمل الخطوات في صفحة Google ثم اضغط مرة أخرى.</Alert>
      )}
      <Buttons>
        <Button
          busy={busy}
          onClick={() =>
            run(async () => {
              const answer = await api.post<GoogleDrive>('/api/google-drive/connection/check')
              setWaiting(answer.state === 'CODE')
              return answer
            }, connected)
          }
        >
          وافقت في صفحة Google
        </Button>
        <Button variant="secondary" busy={busy} onClick={() => run(cancel)}>
          إلغاء
        </Button>
      </Buttons>
    </>
  )
}

/** Connecting again needs no new password, and is complete here. */
const connected = ({ state }: GoogleDrive) =>
  state === 'CONNECTED' ? 'تم الربط مع Google Drive' : ''

function PasswordStep({ run, busy, password }: StepProps & { password: string | null }) {
  const [saved, setSaved] = useState(false)
  if (!password)
    return (
      <>
        <p>كلمة سر التشفير ظهرت مرة واحدة قبل إكمال الربط. ابدأ من جديد لتأخذ كلمة سر جديدة.</p>
        <Buttons>
          <Button busy={busy} onClick={() => run(cancel)}>
            البدء من جديد
          </Button>
        </Buttons>
      </>
    )
  return (
    <>
      <p>
        وافقت Google. بقيت خطوة واحدة: هذه كلمة سر التشفير، ومن دونها لا تُفتح النسخ التي في Google
        Drive أبدًا.
      </p>
      <strong
        dir="ltr"
        className="border border-line p-4 text-end text-lg whitespace-nowrap select-all tablet:text-[22px]"
      >
        {password}
      </strong>
      <Alert tone="warn">
        لن تظهر مرة أخرى. اكتبها على ورقة مع تاريخ اليوم، واحفظها خارج المحل وليس في Google Drive
        نفسه.
      </Alert>
      <Checkbox
        label="كتبت كلمة السر وحفظتها خارج المحل"
        checked={saved}
        onChange={setSaved}
        disabled={busy}
      />
      <Buttons>
        <Button
          disabled={!saved}
          busy={busy}
          onClick={() => run(() => api.post('/api/google-drive/connection/confirm'), connected)}
        >
          إكمال الربط
        </Button>
        <Button variant="secondary" busy={busy} onClick={() => run(cancel)}>
          إلغاء
        </Button>
      </Buttons>
    </>
  )
}

function Connected({ run, busy, drive }: StepProps & { drive: GoogleDrive }) {
  const [asking, setAsking] = useState(false)
  const ended = drive.problem === 'DRIVE_ENDED'
  return (
    <>
      <dl className="grid gap-4 tablet:grid-cols-2">
        <Fact label="الحساب">
          <span dir="ltr" className="break-all">
            {drive.account || 'غير معروف'}
          </span>
        </Fact>
        <Fact label="آخر رفع ناجح">
          {drive.uploadedAt ? formatMoment(drive.uploadedAt) : 'لا يوجد بعد'}
        </Fact>
      </dl>
      {drive.uploading && (
        <p className="text-muted">
          الرفع مستمر، والبيع لا ينتظره. حدّث الصفحة بعد دقائق لترى النتيجة.
        </p>
      )}
      {/* The warnings say the same about these two */}
      {drive.failure && !ended && drive.problem !== 'DRIVE_FULL' && !drive.uploading && (
        <p className="text-muted">لم ينجح آخر رفع: {drive.failure}. يعيد النظام المحاولة وحده.</p>
      )}
      <Buttons>
        {ended ? (
          <Button
            busy={busy}
            onClick={() => run(() => api.post('/api/google-drive/connection', {}))}
          >
            ربط من جديد
          </Button>
        ) : (
          <Button
            variant="secondary"
            busy={busy}
            onClick={() =>
              run(
                () => api.post('/api/google-drive/upload'),
                (answer) =>
                  answer.failure || answer.uploading ? '' : 'أحدث نسخة موجودة في Google Drive',
              )
            }
          >
            ارفع الآن
          </Button>
        )}
        <Button variant="secondary" busy={busy} onClick={() => setAsking(true)}>
          فصل
        </Button>
      </Buttons>
      <Dialog
        open={asking}
        title="فصل Google Drive؟"
        onClose={() => setAsking(false)}
        actions={
          <Button
            variant="danger"
            onClick={() => {
              setAsking(false)
              run(cancel, () => 'تم فصل Google Drive')
            }}
          >
            فصل
          </Button>
        }
      >
        <p>
          يتوقف رفع النسخ. الملفات التي في حسابك تبقى، وتحتاج كلمة سر التشفير التي حفظتها. إذا ربطت
          مرة أخرى تأخذ كلمة سر جديدة للملفات الجديدة.
        </p>
      </Dialog>
    </>
  )
}

function useGoogleDrive() {
  const [drive, setDrive] = useState<GoogleDrive | null>(null)
  const [failure, setFailure] = useState('')
  const [version, setVersion] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api.get<GoogleDrive>('/api/google-drive', request.signal).then(
      (answer) => {
        // The one-time password is only on the page
        setDrive((shown) =>
          shown?.password && answer.state === 'PASSWORD'
            ? { ...answer, password: shown.password }
            : answer,
        )
        setFailure('')
      },
      (error: unknown) => {
        if (request.signal.aborted) return
        setFailure(error instanceof ApiError ? error.message : String(error))
      },
    )
    return () => request.abort()
  }, [version])

  const reload = useCallback(() => setVersion((current) => current + 1), [])
  return { drive, failure, setDrive, reload }
}
