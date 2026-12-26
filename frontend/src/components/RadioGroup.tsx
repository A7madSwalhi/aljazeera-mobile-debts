import { useId } from 'react'

type RadioGroupProps<Value extends string> = {
  legend: string
  /** The value of each choice and its text, in the order they are shown. */
  options: Record<Value, string>
  value: Value
  onChange: (value: Value) => void
}

export function RadioGroup<Value extends string>({
  legend,
  options,
  value,
  onChange,
}: RadioGroupProps<Value>) {
  const name = useId()
  return (
    <fieldset>
      <legend className="mb-1 font-semibold">{legend}</legend>
      <div className="flex flex-wrap gap-x-7 gap-y-1">
        {(Object.keys(options) as Value[]).map((option) => (
          <label
            key={option}
            className="inline-flex min-h-11 min-w-11 cursor-pointer items-center gap-2.5"
          >
            <input
              type="radio"
              name={name}
              className="size-5 flex-none accent-green"
              checked={value === option}
              onChange={() => onChange(option)}
            />
            {options[option]}
          </label>
        ))}
      </div>
    </fieldset>
  )
}
