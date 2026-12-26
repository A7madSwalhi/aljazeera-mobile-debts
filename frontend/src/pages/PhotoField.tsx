import { useEffect, useId, useMemo, useRef, useState } from 'react'
import { Button } from '../components/Button.tsx'
import { rowButton } from '../components/button-class.ts'
import { BROKEN_PHOTO, checkPhoto } from '../product-photo.ts'

type PhotoFieldProps = {
  /** The address of the photo on the server, or null without one. */
  saved: string | null
  /** Chosen now and not sent yet. Null removes the saved one, and undefined keeps it. */
  photo: File | null | undefined
  error?: string
  onChange: (photo: File | null | undefined, error?: string) => void
}

/** Choosing, replacing and removing a photo. Nothing is sent before the form is saved. */
export function PhotoField({ saved, photo, error, onChange }: PhotoFieldProps) {
  const id = useId()
  const input = useRef<HTMLInputElement>(null)
  const [missing, setMissing] = useState(false)
  const preview = useMemo(() => photo && URL.createObjectURL(photo), [photo])
  useEffect(() => () => void (preview && URL.revokeObjectURL(preview)), [preview])
  const shown = preview ?? (photo === null || missing ? null : saved)

  /** The same file can be chosen again after it. */
  function clear() {
    if (input.current) input.current.value = ''
  }

  async function choose(file: File | undefined) {
    // Closing the window of the files keeps what was there
    if (!file) return
    const problem = await checkPhoto(file)
    if (problem) {
      clear()
      onChange(photo, problem)
    } else {
      onChange(file)
    }
  }

  return (
    <div className="flex flex-[1_1_100%] flex-wrap items-center gap-4">
      {shown ? (
        <img
          src={shown}
          alt="معاينة صورة السلعة"
          className="size-26 flex-none border border-line object-cover"
          onError={() => {
            if (!photo) return setMissing(true)
            clear()
            onChange(undefined, BROKEN_PHOTO)
          }}
        />
      ) : (
        <div className="flex size-26 flex-none items-center justify-center border border-dashed border-field-line text-center text-sm text-muted">
          دون صورة
        </div>
      )}
      <div className="flex min-w-0 flex-[1_1_260px] flex-col gap-1.5">
        <label htmlFor={id} className="font-semibold">
          صورة السلعة (اختياري)
        </label>
        <input
          ref={input}
          id={id}
          type="file"
          accept="image/jpeg,image/png,image/webp"
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? `${id}-hint ${id}-error` : `${id}-hint`}
          className="min-h-11 w-full min-w-0 text-base file:me-3 file:min-h-11 file:cursor-pointer file:border file:border-solid file:border-field-line file:bg-sheet file:px-3.5 file:text-[15px] file:text-ink hover:file:bg-row-hover"
          onChange={(event) => choose(event.target.files?.[0])}
        />
        <p id={`${id}-hint`} className="text-sm text-muted">
          JPG أو PNG أو WebP، حتى 5 ميجابايت.
        </p>
        {error && (
          <p id={`${id}-error`} role="alert" className="font-semibold text-danger">
            {error}
          </p>
        )}
      </div>
      {shown && (
        <Button
          variant="secondary"
          className={rowButton}
          onClick={() => {
            clear()
            onChange(null)
            // This button leaves with the photo
            input.current?.focus()
          }}
        >
          إزالة الصورة
        </Button>
      )}
    </div>
  )
}
