import { useEffect, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Card } from '../components/Card.tsx'
import { ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { ShopForm, type Settings } from './ShopForm.tsx'

/** The shop details and the late days. Only for ADMIN. */
export function SettingsPage({ title }: { title: string }) {
  const { settings, failure, version, reload } = useSettings()
  const [saved, setSaved] = useState(false)
  const messageBox = useRef<HTMLDivElement>(null)

  /** At the top of the page, so the focus also brings it into view. */
  function showSaved() {
    flushSync(() => setSaved(true))
    messageBox.current?.focus()
  }

  return (
    <Page title={title}>
      {saved && (
        <div ref={messageBox} tabIndex={-1} className="outline-none">
          <Alert tone="ok">حُفظت الإعدادات</Alert>
        </div>
      )}
      <Card title="بيانات المحل">
        {failure ? (
          <ErrorState message={failure} onRetry={reload} />
        ) : settings ? (
          <ShopForm
            settings={settings}
            // The button that asked for them is gone
            autoFocus={version > 0}
            onEdit={() => setSaved(false)}
            onSaved={showSaved}
            onReload={reload}
          />
        ) : (
          <LoadingState />
        )}
      </Card>
    </Page>
  )
}

function useSettings() {
  const [settings, setSettings] = useState<Settings | null>(null)
  const [failure, setFailure] = useState('')
  const [version, setVersion] = useState(0)

  useEffect(() => {
    const request = new AbortController()
    api.get<Settings>('/api/settings', request.signal).then(setSettings, (error: unknown) => {
      if (request.signal.aborted) return
      setFailure(error instanceof ApiError ? error.message : String(error))
    })
    return () => request.abort()
  }, [version])

  function reload() {
    setSettings(null)
    setFailure('')
    setVersion((current) => current + 1)
  }

  return { settings, failure, version, reload }
}
