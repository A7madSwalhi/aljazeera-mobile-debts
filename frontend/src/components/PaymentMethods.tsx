import { useId } from 'react'
import { methodNames, type PaymentMethod } from '../payment-methods.ts'

type PaymentMethodsProps = {
  value: PaymentMethod
  onChange: (method: PaymentMethod) => void
}

export function PaymentMethods({ value, onChange }: PaymentMethodsProps) {
  const name = useId()
  return (
    <fieldset>
      <legend className="mb-1 font-semibold">طريقة الدفع</legend>
      <div className="flex flex-wrap gap-x-7 gap-y-1">
        {(Object.keys(methodNames) as PaymentMethod[]).map((method) => (
          <label
            key={method}
            className="inline-flex min-h-11 min-w-11 cursor-pointer items-center gap-2.5"
          >
            <input
              type="radio"
              name={name}
              className="size-5 flex-none accent-green"
              checked={value === method}
              onChange={() => onChange(method)}
            />
            {methodNames[method]}
          </label>
        ))}
      </div>
    </fieldset>
  )
}
