import type { ReactNode } from 'react'
import { Button } from './Button.tsx'

const box = 'flex flex-col items-center gap-4 px-5 py-8 text-center'

export function LoadingState({ message = 'جارٍ التحميل…' }: { message?: string }) {
  return (
    <div role="status" className={`${box} text-muted`}>
      <span aria-hidden="true" className="size-4 rotate-45 bg-gold motion-safe:animate-pulse" />
      <p>{message}</p>
    </div>
  )
}

export function EmptyState({ message, action }: { message: string; action?: ReactNode }) {
  return (
    <div className={`${box} text-muted`}>
      <p>{message}</p>
      {action}
    </div>
  )
}

export function ErrorState({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div role="alert" className={box}>
      <p className="font-semibold text-danger">{message}</p>
      {onRetry && (
        <Button variant="secondary" onClick={onRetry}>
          إعادة المحاولة
        </Button>
      )}
    </div>
  )
}
