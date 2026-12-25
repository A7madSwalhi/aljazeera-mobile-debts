import { useId, type ReactNode } from 'react'

export type FieldFrameProps = {
  label: string
  /** Keeps the label for screen readers only, for example a search box in a toolbar. */
  hideLabel?: boolean
  hint?: ReactNode
  error?: ReactNode
  className?: string
}

type ControlProps = {
  id: string
  'aria-invalid': true | undefined
  'aria-describedby': string | undefined
  className: string
}

const control =
  'min-h-12 w-full min-w-0 border bg-sheet px-3.5 text-base text-ink ' +
  'disabled:cursor-not-allowed disabled:bg-line-soft disabled:text-muted'

/** Label above, control, then hint and error, all linked for screen readers. */
export function FieldFrame({
  label,
  hideLabel = false,
  hint,
  error,
  className = '',
  children,
}: FieldFrameProps & { children: (props: ControlProps) => ReactNode }) {
  const id = useId()
  const hintId = `${id}-hint`
  const errorId = `${id}-error`
  const describedBy = [hint && hintId, error && errorId].filter(Boolean).join(' ')

  return (
    <div className={`flex min-w-0 flex-col gap-1.5 ${className}`}>
      <label htmlFor={id} className={hideLabel ? 'sr-only' : 'font-semibold'}>
        {label}
      </label>
      {children({
        id,
        'aria-invalid': error ? true : undefined,
        'aria-describedby': describedBy || undefined,
        className: `${control} ${error ? 'border-danger' : 'border-field-line'}`,
      })}
      {hint && (
        <p id={hintId} className="text-sm text-muted">
          {hint}
        </p>
      )}
      {error && (
        <p id={errorId} role="alert" className="font-semibold text-danger">
          {error}
        </p>
      )}
    </div>
  )
}
