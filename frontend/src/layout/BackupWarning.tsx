import { useEffect, useState } from 'react'
import { Link, useLocation } from 'react-router'
import { api } from '../api/client.ts'
import { describeProblem, type BackupStatus } from '../backups.ts'
import { Alert } from '../components/Alert.tsx'
import { useCurrentUser } from '../session.ts'

const SETTINGS = '/settings'

/**
 * On every page of an ADMIN while the backups have a problem: nobody opens the settings to look.
 * Asked with each page and not by a timer, which would keep the session open.
 */
export function BackupWarning() {
  const admin = useCurrentUser().role === 'ADMIN'
  const { key, pathname } = useLocation()
  const [problem, setProblem] = useState('')
  // The settings show it beside the backups themselves
  const wanted = admin && pathname !== SETTINGS

  useEffect(() => {
    if (!wanted) return
    const request = new AbortController()
    api.get<BackupStatus>('/api/backups/status', request.signal).then(
      (status) => setProblem(describeProblem(status)),
      // The page itself shows that the system does not answer
      () => {},
    )
    return () => request.abort()
  }, [wanted, key])

  if (!wanted || !problem) return null
  return (
    <Alert tone="warn">
      {problem}{' '}
      <Link to={SETTINGS} className="inline-flex min-h-11 items-center">
        فتح النسخ الاحتياطي
      </Link>
    </Alert>
  )
}
