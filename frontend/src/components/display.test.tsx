import { render, screen, within } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { Alert } from './Alert.tsx'
import { LedgerTable } from './LedgerTable.tsx'
import { Money } from './Money.tsx'
import { Phone } from './Phone.tsx'

it.each([
  ['150.000', '150.000 د.أ'],
  ['150.5', '150.500 د.أ'],
  ['0', '0.000 د.أ'],
  ['-20.250', '-20.250 د.أ'],
  // لا تقريب: float كان سيغيّر هذا الرقم
  ['999999999999999999.999', '999999999999999999.999 د.أ'],
  ['1.0005', '1.0005 د.أ'],
])('shows the amount %s as %s', (amount, expected) => {
  const { container } = render(<Money amount={amount} />)
  expect(container).toHaveTextContent(expected)
  expect(container.querySelector('bdi')).toHaveAttribute('dir', 'ltr')
})

it('leaves the currency out when the column names it', () => {
  const { container } = render(<Money amount="85.500" currency={false} />)
  expect(container.textContent).toBe('85.500')
})

it.each([
  ['0790000103', '079 000 0103'],
  ['065000000', '065000000'],
  ['+962790000103', '+962790000103'],
])('shows the phone %s as %s', (number, expected) => {
  const { container } = render(<Phone number={number} />)
  expect(container.textContent).toBe(expected)
})

it('announces problems as alerts and success as a status', () => {
  render(
    <>
      <Alert tone="warn">انتبه</Alert>
      <Alert tone="ok">حُفظت</Alert>
    </>,
  )
  expect(screen.getByRole('alert')).toHaveTextContent('انتبه')
  expect(screen.getByRole('status')).toHaveTextContent('حُفظت')
})

it('is a named table whose cells carry the column name for the cards', () => {
  render(
    <LedgerTable
      caption="المدينون"
      columns={[
        { key: 'no', header: 'م', cell: () => 1, tableOnly: true },
        { key: 'name', header: 'الزبون', cell: (row) => row.name, rowHeader: true },
        { key: 'note', header: 'ملاحظة', cell: (row) => row.note },
      ]}
      rows={[
        { name: 'خالد', note: 'دفتر' },
        { name: 'سارة', note: null },
      ]}
      rowKey={(row) => row.name}
    />,
  )
  const table = screen.getByRole('table', { name: 'المدينون' })
  expect(within(table).getAllByRole('columnheader')).toHaveLength(3)
  const row = within(table).getByRole('row', { name: /سارة/ })
  expect(within(row).getByRole('rowheader')).toHaveAttribute('data-label', 'الزبون')
  const [no, note] = within(row).getAllByRole('cell')
  expect(no).toHaveAttribute('data-table-only')
  expect(note).toHaveAttribute('data-label', 'ملاحظة')
  expect(note).toBeEmptyDOMElement()
})

it('lets the keyboard scroll a wide table, without a second region of the same name', () => {
  vi.stubGlobal(
    'ResizeObserver',
    class {
      private readonly report: () => void
      constructor(report: () => void) {
        this.report = report
      }
      observe() {
        this.report()
      }
      disconnect() {}
    },
  )
  const width = vi.spyOn(Element.prototype, 'scrollWidth', 'get').mockReturnValue(660)
  render(
    <section aria-label="الفواتير">
      <LedgerTable
        caption="الفواتير"
        columns={[{ key: 'no', header: 'الرقم', cell: (no: number) => no }]}
        rows={[1]}
        rowKey={(no) => no}
      />
    </section>,
  )
  expect(screen.getByRole('group', { name: 'الفواتير' })).toHaveAttribute('tabindex', '0')
  expect(screen.getAllByRole('region')).toHaveLength(1)
  width.mockRestore()
  vi.unstubAllGlobals()
})
