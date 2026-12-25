import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { expect, it, vi } from 'vitest'
import { Checkbox } from './Checkbox.tsx'
import { Field } from './Field.tsx'
import { Select } from './Select.tsx'

type Kind = 'text' | 'amount' | 'phone' | 'integer'

function Harness({ kind, initial = '' }: { kind: Kind; initial?: string }) {
  const [value, setValue] = useState(initial)
  return <Field label="القيمة" kind={kind} value={value} onChange={setValue} />
}

const input = () => screen.getByLabelText<HTMLInputElement>('القيمة')

it('turns a typed ١٥٠٫٥ into 150.5', async () => {
  render(<Harness kind="amount" />)
  await userEvent.type(input(), '١٥٠٫٥')
  expect(input()).toHaveValue('150.5')
  expect(input()).toHaveAttribute('inputmode', 'decimal')
})

it('turns a pasted ١٥٠٫٥ into 150.5', async () => {
  render(<Harness kind="amount" />)
  await userEvent.click(input())
  await userEvent.paste(' ١٥٠٫٥ ')
  expect(input()).toHaveValue('150.5')
})

it('keeps the caret in place when a digit is typed in the middle', async () => {
  render(<Harness kind="amount" initial="19" />)
  await userEvent.type(input(), '٥٦', { initialSelectionStart: 1, initialSelectionEnd: 1 })
  expect(input()).toHaveValue('1569')
  expect(input().selectionStart).toBe(3)
})

it.each([
  ['phone', '٠٧٩ ٠٠٠', '079 000', 'tel'],
  ['integer', '١٢', '12', 'numeric'],
] as const)('converts digits in a %s field', async (kind, typed, expected, inputMode) => {
  render(<Harness kind={kind} />)
  await userEvent.type(input(), typed)
  expect(input()).toHaveValue(expected)
  expect(input()).toHaveAttribute('inputmode', inputMode)
})

it('leaves ordinary text as typed', async () => {
  render(<Harness kind="text" />)
  await userEvent.type(input(), 'عمارة ٥')
  expect(input()).toHaveValue('عمارة ٥')
})

it('links the hint and the error to the field', () => {
  render(<Field label="القيمة" value="" onChange={() => {}} hint="بالدينار" error="أدخل مبلغًا" />)
  expect(input()).toBeInvalid()
  expect(input()).toHaveAccessibleDescription('بالدينار أدخل مبلغًا')
  expect(screen.getByRole('alert')).toHaveTextContent('أدخل مبلغًا')
})

it('has no error state without an error', () => {
  render(<Field label="القيمة" value="" onChange={() => {}} />)
  expect(input()).toBeValid()
  expect(input()).not.toHaveAttribute('aria-describedby')
})

it('selects an option', async () => {
  const onChange = vi.fn()
  render(
    <Select
      label="طريقة الدفع"
      options={[
        { value: 'cash', label: 'نقدًا' },
        { value: 'cliq', label: 'كليك' },
      ]}
      value="cash"
      onChange={onChange}
    />,
  )
  await userEvent.selectOptions(screen.getByLabelText('طريقة الدفع'), 'كليك')
  expect(onChange).toHaveBeenCalledWith('cliq')
})

it('toggles a checkbox with the space key', async () => {
  const onChange = vi.fn()
  render(<Checkbox label="إظهار الموقوفين" checked={false} onChange={onChange} />)
  await userEvent.tab()
  expect(screen.getByLabelText('إظهار الموقوفين')).toHaveFocus()
  await userEvent.keyboard(' ')
  expect(onChange).toHaveBeenCalledWith(true)
})
