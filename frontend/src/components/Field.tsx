import type { ChangeEvent, ComponentProps, ReactNode } from 'react'
import { toAmountText, toLatinDigits } from './digits.ts'
import { FieldFrame, type FieldFrameProps } from './FieldFrame.tsx'

/** Kinds that hold digits: which keyboard the phone shows, and how typed text is converted. */
const kinds = {
  amount: { inputMode: 'decimal', convert: toAmountText },
  phone: { inputMode: 'tel', convert: toLatinDigits },
  integer: { inputMode: 'numeric', convert: toLatinDigits },
} as const

type FieldProps = FieldFrameProps &
  Omit<ComponentProps<'input'>, 'id' | 'value' | 'onChange' | 'children'> & {
    kind?: 'text' | keyof typeof kinds
    /** For the one amount that the page is about. */
    large?: boolean
    /** A button beside the input, or under it when there is no room. */
    action?: ReactNode
    value: string
    onChange: (value: string) => void
  }

export function Field({
  label,
  hideLabel,
  hint,
  error,
  className,
  kind = 'text',
  large = false,
  action,
  onChange,
  ...rest
}: FieldProps) {
  const digits = kind === 'text' ? undefined : kinds[kind]
  const ltr = digits !== undefined || rest.dir === 'ltr'

  function handleChange(event: ChangeEvent<HTMLInputElement>) {
    const input = event.target
    if (digits) {
      const typed = input.value
      const converted = digits.convert(typed)
      if (converted !== typed) {
        // Converted here and not only in state, or the caret would jump to the end
        const caret = digits.convert(typed.slice(0, input.selectionStart ?? typed.length)).length
        input.value = converted
        input.setSelectionRange(caret, caret)
      }
    }
    onChange(input.value)
  }

  return (
    <FieldFrame {...{ label, hideLabel, hint, error, className }}>
      {(control) => {
        const input = (
          <input
            autoComplete="off"
            {...(digits && { inputMode: digits.inputMode, dir: 'ltr' })}
            {...rest}
            {...control}
            // In an LTR input "end" is the right side, where Arabic readers expect the value
            className={`${control.className} ${ltr ? 'text-end' : ''} ${digits ? 'tabular-nums' : ''} ${large ? 'min-h-16! text-[32px]! font-semibold' : ''} ${action ? 'flex-[1_1_220px]' : ''}`}
            onChange={handleChange}
          />
        )
        if (!action) return input
        return (
          <div className="flex flex-wrap gap-3">
            {input}
            {action}
          </div>
        )
      }}
    </FieldFrame>
  )
}
