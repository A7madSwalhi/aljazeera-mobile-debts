import type { ReactNode, Ref } from 'react'
import { Alert } from '../components/Alert.tsx'
import { Button } from '../components/Button.tsx'

export type Difference = {
  label: string
  /** As saved now. */
  current: ReactNode
  /** As typed. */
  typed: ReactNode
}

type EditConflictProps = {
  /** Takes the focus when the save is refused. */
  ref: Ref<HTMLDivElement>
  /** From the server. */
  message: string
  differences: Difference[]
  /** Drops what was typed. */
  onTakeCurrent: () => void
}

/** Someone else saved first: what is saved now beside what the user typed, to choose knowingly. */
export function EditConflict({ ref, message, differences, onTakeCurrent }: EditConflictProps) {
  return (
    <div ref={ref} tabIndex={-1} className="outline-none">
      <Alert tone="warn">
        <div className="flex flex-col items-start gap-2.5">
          <p>{message}</p>
          {differences.length > 0 ? (
            <ul className="flex flex-col gap-2">
              {differences.map(({ label, current, typed }) => (
                <li key={label} className="wrap-anywhere">
                  <strong>{label}:</strong> المحفوظ الآن {current || 'فارغ'}، وفي نموذجك{' '}
                  {typed || 'فارغ'}
                </li>
              ))}
            </ul>
          ) : (
            <p>ما في نموذجك يطابق المحفوظ الآن.</p>
          )}
          <p>عدّل ما تريد ثم احفظ، أو خذ البيانات المحفوظة.</p>
          <Button variant="secondary" onClick={onTakeCurrent}>
            أخذ البيانات المحفوظة
          </Button>
        </div>
      </Alert>
    </div>
  )
}
