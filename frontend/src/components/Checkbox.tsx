import type { ComponentProps } from 'react'

type CheckboxProps = Omit<ComponentProps<'input'>, 'type' | 'onChange' | 'checked'> & {
  label: string
  /** Keeps the label for screen readers only, for example in a table with a header. */
  hideLabel?: boolean
  checked: boolean
  onChange: (checked: boolean) => void
}

export function Checkbox({ label, hideLabel, onChange, className = '', ...rest }: CheckboxProps) {
  return (
    <label
      className={`inline-flex min-h-11 min-w-11 cursor-pointer items-center gap-2.5 has-disabled:cursor-not-allowed has-disabled:text-muted ${className}`}
    >
      <input
        {...rest}
        type="checkbox"
        className="size-5.5 flex-none accent-green"
        onChange={(event) => onChange(event.target.checked)}
      />
      {hideLabel ? <span className="sr-only">{label}</span> : label}
    </label>
  )
}
