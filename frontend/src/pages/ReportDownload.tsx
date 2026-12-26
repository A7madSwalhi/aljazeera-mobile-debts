import { useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'
import { saveFile } from '../save-file.ts'

type ReportDownloadProps = {
  path: `/api/${string}`
  /** When the page shows nothing to print. */
  disabled: boolean
}

/** The PDF of the report (FR-20). It is asked for here and not by a link, to show a refusal. */
export function ReportDownload({ path, disabled }: ReportDownloadProps) {
  const [state, setState] = useState<'ready' | 'busy' | 'done'>('ready')
  const [failure, setFailure] = useState('')
  const request = useRef<AbortController>(undefined)

  useEffect(() => () => request.current?.abort(), [])

  async function download() {
    const current = new AbortController()
    request.current = current
    setState('busy')
    setFailure('')
    try {
      saveFile(await api.download(path, current.signal))
      setState('done')
    } catch (error) {
      if (current.signal.aborted) return
      setState('ready')
      setFailure(error instanceof ApiError ? error.message : String(error))
    }
  }

  return (
    <div className="flex max-w-full flex-col items-start sm:items-end">
      <Button disabled={disabled} busy={state === 'busy'} onClick={() => void download()}>
        تنزيل PDF للطباعة
      </Button>
      <p aria-live="polite" className="text-muted">
        {state === 'busy' && 'جارٍ تجهيز الملف…'}
        {state === 'done' && 'نُزّل الملف.'}
      </p>
      {failure && (
        <div className="mt-2 max-w-md">
          <Alert tone="danger">{failure}</Alert>
        </div>
      )}
    </div>
  )
}
