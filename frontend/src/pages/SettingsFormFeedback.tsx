import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'

type SettingsFormFeedbackProps = {
  failure: string
  /** Someone else saved first. */
  outdated: string
  reloadLabel?: string
  onReload: () => void
}

/** Why the settings were not saved, above the button that saves them. */
export function SettingsFormFeedback({
  failure,
  outdated,
  reloadLabel = 'عرض الإعدادات الحالية',
  onReload,
}: SettingsFormFeedbackProps) {
  return (
    <>
      {failure && <Alert tone="danger">{failure}</Alert>}
      {outdated && (
        <Alert tone="warn">
          <p className="mb-3">{outdated}</p>
          <Button variant="secondary" onClick={onReload}>
            {reloadLabel}
          </Button>
        </Alert>
      )}
    </>
  )
}
