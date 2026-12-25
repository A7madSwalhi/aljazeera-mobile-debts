import { useRouteError } from 'react-router'
import { ApiError } from '../api/client.ts'
import { ErrorState } from '../components/states.tsx'

/** Shown in place of a page that broke or could not load. */
export function RouteError() {
  const error = useRouteError()
  return (
    <ErrorState
      message={error instanceof ApiError ? error.message : 'حدث خطأ غير متوقع.'}
      onRetry={() => window.location.reload()}
    />
  )
}
