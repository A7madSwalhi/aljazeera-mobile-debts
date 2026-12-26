import { act, fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { expect, it, vi } from 'vitest'
import { Button } from './Button.tsx'
import { ConfirmStep } from './ConfirmStep.tsx'
import { Dialog } from './Dialog.tsx'
import { Pagination } from './Pagination.tsx'
import { ErrorState } from './states.tsx'

const button = (name: string) => screen.getByRole('button', { name })

it.each(['{Enter}', ' '])('presses a button with the key %j', async (key) => {
  const onClick = vi.fn()
  render(<Button onClick={onClick}>حفظ</Button>)
  await userEvent.tab()
  await userEvent.keyboard(key)
  expect(onClick).toHaveBeenCalledOnce()
})

it('ignores a busy button and keeps its focus', async () => {
  const onClick = vi.fn()
  const onSubmit = vi.fn((event: React.FormEvent) => event.preventDefault())
  render(
    <form onSubmit={onSubmit}>
      <Button type="submit" busy onClick={onClick}>
        حفظ
      </Button>
    </form>,
  )
  await userEvent.click(button('حفظ'))
  await userEvent.keyboard('{Enter}')
  expect(onClick).not.toHaveBeenCalled()
  expect(onSubmit).not.toHaveBeenCalled()
  expect(button('حفظ')).toHaveFocus()
})

function renderConfirm(onConfirm: () => void | Promise<void>, onBack = vi.fn()) {
  render(
    <ConfirmStep
      title="تأكد من المبلغ"
      confirmLabel="حفظ الدفعة"
      backLabel="تعديل المبلغ"
      onConfirm={onConfirm}
      onBack={onBack}
    >
      <p>50.000</p>
    </ConfirmStep>,
  )
  return onBack
}

it('confirms once however many times it is pressed, then works again', async () => {
  let finish = () => {}
  const onConfirm = vi.fn(() => new Promise<void>((resolve) => (finish = resolve)))
  const onBack = renderConfirm(onConfirm)

  await userEvent.dblClick(button('حفظ الدفعة'))
  await userEvent.click(button('تعديل المبلغ'))
  expect(onConfirm).toHaveBeenCalledOnce()
  expect(onBack).not.toHaveBeenCalled()

  await act(async () => finish())
  await userEvent.click(button('حفظ الدفعة'))
  expect(onConfirm).toHaveBeenCalledTimes(2)
})

it('is not confirmed by the second half of a double click on what opened it', () => {
  const onConfirm = vi.fn()
  renderConfirm(onConfirm)
  fireEvent.click(button('حفظ الدفعة'), { detail: 2 })
  expect(onConfirm).not.toHaveBeenCalled()
  // The keyboard sends 0
  fireEvent.click(button('حفظ الدفعة'), { detail: 0 })
  expect(onConfirm).toHaveBeenCalledOnce()
})

it('moves the focus to the review, before its buttons', async () => {
  const onBack = renderConfirm(vi.fn())
  expect(screen.getByRole('group', { name: 'تأكد من المبلغ' })).toHaveFocus()
  await userEvent.tab()
  expect(button('حفظ الدفعة')).toHaveFocus()
  await userEvent.tab()
  await userEvent.keyboard('{Enter}')
  expect(onBack).toHaveBeenCalledOnce()
})

function DialogHarness() {
  const [open, setOpen] = useState(false)
  return (
    <>
      <Button onClick={() => setOpen(true)}>فتح</Button>
      <Dialog open={open} title="إيقاف الزبون" onClose={() => setOpen(false)}>
        <p>متأكد؟</p>
      </Dialog>
    </>
  )
}

it('opens a dialog on its title and closes it', async () => {
  render(<DialogHarness />)
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  await userEvent.click(button('فتح'))
  expect(screen.getByRole('dialog', { name: 'إيقاف الزبون' })).toBeVisible()
  expect(screen.getByRole('heading', { name: 'إيقاف الزبون' })).toHaveFocus()
  await userEvent.click(button('رجوع'))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('asks the parent when Escape cancels the dialog', () => {
  const onClose = vi.fn()
  render(
    <Dialog open title="إيقاف الزبون" onClose={onClose}>
      <p>متأكد؟</p>
    </Dialog>,
  )
  const cancel = new Event('cancel', { cancelable: true })
  act(() => void screen.getByRole('dialog').dispatchEvent(cancel))
  expect(cancel.defaultPrevented).toBe(true)
  expect(onClose).toHaveBeenCalledOnce()
})

it.each([
  { page: 0, total: 45, text: 'من 1 إلى 20، المجموع 45', previous: false, next: true },
  { page: 1, total: 45, text: 'من 21 إلى 40، المجموع 45', previous: true, next: true },
  { page: 2, total: 45, text: 'من 41 إلى 45، المجموع 45', previous: true, next: false },
  { page: 0, total: 20, text: 'من 1 إلى 20، المجموع 20', previous: false, next: false },
  { page: 0, total: 0, text: 'لا نتائج', previous: false, next: false },
])('describes page $page of $total', ({ page, total, text, previous, next }) => {
  render(<Pagination page={page} size={20} total={total} onChange={() => {}} />)
  expect(screen.getByRole('status')).toHaveTextContent(text)
  expect(button('السابق').hasAttribute('disabled')).toBe(!previous)
  expect(button('التالي').hasAttribute('disabled')).toBe(!next)
})

it('moves between pages', async () => {
  const onChange = vi.fn()
  render(<Pagination page={1} size={20} total={45} onChange={onChange} />)
  await userEvent.click(button('السابق'))
  await userEvent.click(button('التالي'))
  expect(onChange.mock.calls).toEqual([[0], [2]])
})

it('retries after an error', async () => {
  const onRetry = vi.fn()
  render(<ErrorState message="تعذر تحميل البيانات." onRetry={onRetry} />)
  expect(screen.getByRole('alert')).toHaveTextContent('تعذر تحميل البيانات.')
  await userEvent.click(button('إعادة المحاولة'))
  expect(onRetry).toHaveBeenCalledOnce()
})
