import type { ComponentProps } from 'react'
import { FieldFrame, type FieldFrameProps } from './FieldFrame.tsx'

type SelectProps = FieldFrameProps &
  Omit<ComponentProps<'select'>, 'id' | 'value' | 'onChange' | 'children'> & {
    options: readonly { value: string; label: string }[]
    value: string
    onChange: (value: string) => void
  }

export function Select({
  label,
  hideLabel,
  hint,
  error,
  className,
  options,
  onChange,
  ...rest
}: SelectProps) {
  return (
    <FieldFrame {...{ label, hideLabel, hint, error, className }}>
      {(control) => (
        <select {...rest} {...control} onChange={(event) => onChange(event.target.value)}>
          {options.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </select>
      )}
    </FieldFrame>
  )
}
