import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { api, ApiError } from '../api/client.ts'
import {
  backupKinds,
  backupStates,
  describeProblem,
  type Backup,
  type BackupList,
} from '../backups.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { rowButton } from '../components/button-class.ts'
import { Card } from '../components/Card.tsx'
import { LedgerTable, type LedgerColumn } from '../components/LedgerTable.tsx'
import { EmptyState, ErrorState, LoadingState } from '../components/states.tsx'
import { formatMoment } from '../shop-date.ts'

/** Rows before the button that shows the rest. */
const FIRST = 10

type BackupCardProps = {
  /** The time and the number. The copies do not wait for them. */
  form: ReactNode
  /** What was done, at the top of the page. An empty text takes the last one away. */
  onDone: (message: string) => void
}

/** The daily backup, the button for one now, and the copies to download (FR-13). */
export function BackupCard({ form, onDone }: BackupCardProps) {
  const { list, failure, setList, reload } = useBackups()
  const working = useRef(false)
  const [busy, setBusy] = useState(false)
  const [refusal, setRefusal] = useState('')
  const [all, setAll] = useState(false)

  /** One thing at a time, with its error in the card. */
  async function run(work: () => Promise<string>) {
    // A ref, because a second click arrives before the state changes
    if (working.current) return
    working.current = true
    setBusy(true)
    setRefusal('')
    onDone('')
    try {
      onDone(await work())
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      setRefusal(error.message)
      reload()
    } finally {
      working.current = false
      setBusy(false)
    }
  }

  const create = () =>
    run(async () => {
      setList(await api.post<BackupList>('/api/backups'))
      return 'اكتملت النسخة الاحتياطية'
    })

  const download = ({ id, createdAt }: Backup) =>
    run(async () => {
      const path = `/api/backups/${id}/file` as const
      try {
        // The browser would only say that the download failed, so the page asks first
        await api.head(path)
      } catch (error) {
        if (error instanceof ApiError && [404, 409].includes(error.status))
          throw new ApiError(error.status, 'ملف النسخة ناقص أو مفقود. نزّل نسخة أخرى من القائمة.')
        throw error
      }
      const link = document.createElement('a')
      link.href = path
      link.download = ''
      link.click()
      return `بدأ تنزيل نسخة ${formatMoment(createdAt)}`
    })

  const columns: LedgerColumn<Backup>[] = [
    ...dataColumns,
    {
      key: 'action',
      header: 'الإجراء',
      cell: (backup) =>
        backup.status === 'DONE' ? (
          <Button
            variant="secondary"
            className={rowButton}
            aria-label={`تنزيل نسخة ${formatMoment(backup.createdAt)}`}
            onClick={() => download(backup)}
          >
            تنزيل
          </Button>
        ) : null,
    },
  ]
  // Those of Google Drive are in its own card
  const problem = list && !list.status.problem?.startsWith('DRIVE_') && describeProblem(list.status)
  const rows = list?.backups ?? []

  return (
    <Card
      title="النسخ الاحتياطي"
      flush
      action={
        <Button variant="secondary" busy={busy} onClick={create}>
          نسخة احتياطية الآن
        </Button>
      }
    >
      <div className="flex flex-col gap-5 border-b border-line px-5 pt-4 pb-6">
        {/* Always there, so that a screen reader notices the text */}
        <p role="status" className={busy ? 'text-muted' : 'sr-only'}>
          {busy && 'لحظات، لا تغلق الصفحة…'}
        </p>
        {refusal && <Alert tone="danger">{refusal}</Alert>}
        {/* The refusal says the same about the last one */}
        {problem && !refusal && <Alert tone="warn">{problem}</Alert>}
        {list && (
          <p>
            آخر نسخة ناجحة:{' '}
            <strong>
              {list.status.lastSuccessAt ? formatMoment(list.status.lastSuccessAt) : 'لا توجد'}
            </strong>
          </p>
        )}
        {form}
        <p className="text-muted">
          انسخ الملفات دوريًا على فلاشة أو قرص خارج جهاز المحل، حتى لا تضيع مع الجهاز. الملف فيه كل
          بيانات الزبائن، فاحفظه في مكان آمن.
        </p>
      </div>
      {failure ? (
        <ErrorState message={failure} onRetry={reload} />
      ) : !list ? (
        <LoadingState />
      ) : rows.length === 0 ? (
        <EmptyState message="لا توجد نسخ بعد" />
      ) : (
        <LedgerTable
          caption="النسخ الاحتياطية"
          columns={columns}
          rows={all ? rows : rows.slice(0, FIRST)}
          rowKey={({ id }) => id}
        />
      )}
      {!all && rows.length > FIRST && (
        <div className="border-t border-line px-5 py-4">
          <Button variant="secondary" onClick={() => setAll(true)}>
            عرض كل النسخ ({rows.length})
          </Button>
        </div>
      )}
    </Card>
  )
}

const dataColumns: LedgerColumn<Backup>[] = [
  {
    key: 'date',
    header: 'التاريخ',
    rowHeader: true,
    cell: ({ createdAt }) => <span className="font-semibold">{formatMoment(createdAt)}</span>,
  },
  { key: 'kind', header: 'النوع', cell: ({ kind }) => backupKinds[kind] },
  {
    key: 'status',
    header: 'الحالة',
    cell: ({ status, error }) => (
      <span>
        <span className={`font-semibold ${backupStates[status].tone}`}>
          {backupStates[status].name}
        </span>
        {error && <span className="block text-sm text-muted">{error}</span>}
      </span>
    ),
  },
]

function useBackups() {
  const [list, setList] = useState<BackupList | null>(null)
  const [failure, setFailure] = useState('')
  const [version, setVersion] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api.get<BackupList>('/api/backups', request.signal).then(
      (answer) => {
        setList(answer)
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
  return { list, failure, setList, reload }
}
