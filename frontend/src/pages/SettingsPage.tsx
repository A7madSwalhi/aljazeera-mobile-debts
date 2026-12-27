import { useEffect, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { api, ApiError } from '../api/client.ts'
import { Alert } from '../components/Alert.tsx'
import { Card } from '../components/Card.tsx'
import { ErrorState, LoadingState } from '../components/states.tsx'
import { Page } from '../layout/Page.tsx'
import { BackupCard } from './BackupCard.tsx'
import { BrandNamesCard } from './BrandNamesCard.tsx'
import { BackupForm } from './BackupForm.tsx'
import { GoogleDriveCard } from './GoogleDriveCard.tsx'
import { ShopForm } from './ShopForm.tsx'
import type { Settings } from './use-settings-form.ts'

type FormName = 'shop' | 'backup'

/** The shop details, the late days, the backups and the names of the brands. Only for ADMIN. */
export function SettingsPage({ title }: { title: string }) {
  const { settings, setSettings, failure, reloadedBy, reload } = useSettings()
  const [message, setMessage] = useState('')
  const messageBox = useRef<HTMLDivElement>(null)

  /** At the top of the page, so the focus also brings it into view. */
  function show(text: string) {
    flushSync(() => setMessage(text))
    messageBox.current?.focus()
  }

  function save(saved: Settings) {
    setSettings(saved)
    show('حُفظت الإعدادات')
  }

  return (
    <Page title={title}>
      {message && (
        <div ref={messageBox} tabIndex={-1} className="outline-none">
          <Alert tone="ok">{message}</Alert>
        </div>
      )}
      <Card title="بيانات المحل">
        {failure ? (
          <ErrorState message={failure} onRetry={() => reload('shop')} />
        ) : settings ? (
          <ShopForm
            settings={settings}
            // The button that asked for them is gone
            autoFocus={reloadedBy === 'shop'}
            onEdit={() => setMessage('')}
            onSaved={save}
            onReload={() => reload('shop')}
          />
        ) : (
          <LoadingState />
        )}
      </Card>
      <BackupCard
        form={
          settings && (
            <BackupForm
              settings={settings}
              autoFocus={reloadedBy === 'backup'}
              onEdit={() => setMessage('')}
              onSaved={save}
              onReload={() => reload('backup')}
            />
          )
        }
        onDone={show}
      />
      <GoogleDriveCard onDone={show} />
      <p className="text-muted">
        استرجاع نسخة يستبدل كل البيانات الحالية، لذلك يتم من جهاز المحل نفسه وليس من هذه الصفحة.
      </p>
      <BrandNamesCard onEdit={() => setMessage('')} onSaved={() => show('حُفظت أسماء الشركات')} />
    </Page>
  )
}

function useSettings() {
  const [settings, setSettings] = useState<Settings | null>(null)
  const [failure, setFailure] = useState('')
  const [reloads, setReloads] = useState<{ by: FormName | null; count: number }>({
    by: null,
    count: 0,
  })

  useEffect(() => {
    const request = new AbortController()
    api.get<Settings>('/api/settings', request.signal).then(setSettings, (error: unknown) => {
      if (request.signal.aborted) return
      setFailure(error instanceof ApiError ? error.message : String(error))
    })
    return () => request.abort()
  }, [reloads.count])

  function reload(by: FormName) {
    setSettings(null)
    setFailure('')
    setReloads(({ count }) => ({ by, count: count + 1 }))
  }

  return { settings, setSettings, failure, reloadedBy: reloads.by, reload }
}
