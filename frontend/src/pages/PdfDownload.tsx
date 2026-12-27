import { useEffect, useRef, useState, type ReactNode } from 'react'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import type { ButtonVariant } from '../components/button-class.ts'
import { Button } from '../components/Button.tsx'
import { saveFile } from '../save-file.ts'

type PdfDownloadProps = {
  path: `/api/${string}`
  /** When the page shows nothing to print. */
  disabled?: boolean
  variant?: ButtonVariant
  /** Where it stands: at the end of the title of a page, or at the start of a line. */
  align?: 'start' | 'end'
  className?: string
  children?: ReactNode
}

/** A PDF to print (FR-15, FR-20). It is asked for here and not by a link, to show a refusal. */
export function PdfDownload({
  path,
  disabled = false,
  variant,
  align = 'start',
  className,
  children = 'تنزيل PDF للطباعة',
}: PdfDownloadProps) {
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
    <div
      className={`flex max-w-full flex-col items-start ${align === 'end' ? 'sm:items-end' : ''}`}
    >
      <Button
        variant={variant}
        className={className}
        disabled={disabled}
        busy={state === 'busy'}
        onClick={() => void download()}
      >
        {children}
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
