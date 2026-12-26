import { methodNames, type PaymentMethod } from '../payment-methods.ts'
import { RadioGroup } from './RadioGroup.tsx'

type PaymentMethodsProps = {
  value: PaymentMethod
  onChange: (method: PaymentMethod) => void
}

export function PaymentMethods(props: PaymentMethodsProps) {
  return <RadioGroup legend="طريقة الدفع" options={methodNames} {...props} />
}
