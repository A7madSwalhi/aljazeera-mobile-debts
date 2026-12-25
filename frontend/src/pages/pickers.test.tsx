import {
  act,
  createEvent,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Customer } from './CustomerForm.tsx'
import { CustomerPicker } from './CustomerPicker.tsx'
import type { Product } from './ProductForm.tsx'
import { ProductPicker } from './ProductPicker.tsx'

const product = (id: number, name: string, barcode: string | null = null): Product => ({
  id,
  name,
  categoryId: 1,
  categoryName: 'أجهزة خلوية',
  brand: null,
  barcode,
  faceValue: null,
  defaultPrice: '199.000',
  active: true,
  image: null,
})
const a17 = product(1, 'Samsung Galaxy A17', '6251001')
const a17Case = product(2, 'غطاء Galaxy A17', '62510011')
const a17Pro = product(3, 'Samsung Galaxy A17 Pro')
const stopped = { ...product(4, 'Nokia 105', '777'), active: false }
const sara: Customer = {
  id: 2,
  fullName: 'سارة حداد',
  phone: '0780000102',
  address: null,
  active: true,
  invoiceCount: 0,
  remaining: '0.000',
}

const stoppedCustomer = { ...sara, id: 9, fullName: 'سارة قاسم', active: false }

const fetchMock = vi.fn<typeof fetch>()
/** Every address that was asked for, without /api. */
let asked: string[]
let products: Product[]
/** Answers waiting for release(), in the order they were asked, when `holding`. */
let held: { path: string; release: () => void }[]
let holding: boolean
const scrollIntoView = vi.fn()

beforeEach(() => {
  asked = []
  held = []
  holding = false
  products = [a17, a17Case, a17Pro, stopped]
  Element.prototype.scrollIntoView = scrollIntoView
  vi.stubGlobal('fetch', fetchMock)
  // Ignores the abort, as an answer that arrives at the same moment does
  fetchMock.mockImplementation(async (input) => {
    const url = new URL(String(input), 'http://shop')
    const path = decodeURIComponent(url.pathname + url.search).replace('/api', '')
    asked.push(path)
    const answer = answerTo(url)
    if (holding) await new Promise<void>((release) => held.push({ path, release }))
    return answer
  })
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  scrollIntoView.mockReset()
})

function answerTo({ pathname, searchParams }: URL) {
  const q = (searchParams.get('q') ?? '').toLowerCase()
  const barcode = searchParams.get('barcode')
  // As the server: without the filter the stopped ones come too
  const isWanted = ({ active }: { active: boolean }) =>
    !searchParams.has('active') || String(active) === searchParams.get('active')
  const all =
    pathname === '/api/customers'
      ? [stoppedCustomer, sara].filter(
          (customer) => isWanted(customer) && customer.fullName.includes(q),
        )
      : products.filter((one) =>
          barcode === null
            ? isWanted(one) && `${one.name} ${one.barcode}`.toLowerCase().includes(q)
            : one.barcode === barcode,
        )
  return Response.json({ items: all.slice(0, 6), page: 0, size: 6, total: all.length })
}

async function release(index: number) {
  await act(async () => {
    held[index].release()
    // The answer passes a few promises before the state
    await new Promise((resolve) => setTimeout(resolve))
  })
}

const onSelect = vi.fn<(product: Product) => void>()
const onSubmit = vi.fn()
beforeEach(() => {
  onSelect.mockReset()
  onSubmit.mockReset()
})

function showProducts() {
  render(
    <form
      onSubmit={(event) => {
        event.preventDefault()
        onSubmit()
      }}
    >
      <ProductPicker onSelect={onSelect} />
      <button>حفظ</button>
    </form>,
  )
}
const field = () => screen.getByRole<HTMLInputElement>('combobox')
const options = () => screen.queryAllByRole('option').map((option) => option.textContent)
const highlighted = () => {
  const id = field().getAttribute('aria-activedescendant')
  return id && document.getElementById(id)!.textContent
}
const selected = () => onSelect.mock.calls.map(([one]) => one.name)
const type = (text: string) => userEvent.type(field(), text)
const press = (keys: string) => userEvent.keyboard(keys)
async function find(text: string, count: number) {
  await type(text)
  await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent(/نتائج|لا توجد|لا يوجد/))
  expect(options()).toHaveLength(count)
}

// ---- the list

it('shows the active products while the user types, with one request for a word', async () => {
  showProducts()
  expect(field()).toHaveAttribute('aria-expanded', 'false')
  await find('a17', 3)
  expect(asked).toEqual(['/products?q=a17&active=true&size=6'])
  expect(options()[0]).toBe('Samsung Galaxy A17199.000 د.أ')
  expect(field()).toHaveAttribute('aria-expanded', 'true')
  expect(field()).toHaveAttribute('aria-controls', screen.getByRole('listbox').id)
  expect(field()).toHaveAccessibleName('أضف سلعة')
  expect(screen.getByRole('status')).toHaveTextContent('عدد النتائج: 3. اضغط على السلعة لإضافتها.')
  expect(highlighted()).toBeNull()
})

it('says how many there are when the list is longer', async () => {
  products = Array.from({ length: 9 }, (_, i) => product(i + 1, `زين ${i}`))
  showProducts()
  await find('زين', 6)
  expect(screen.getByRole('status')).toHaveTextContent(
    'تظهر أول 6 نتائج من 9. اكتب كلمة أخرى للتضييق.',
  )
})

it('says when nothing matches, a stopped product too', async () => {
  showProducts()
  await find('nokia', 0)
  expect(screen.getByRole('status')).toHaveTextContent('لا توجد سلعة مطابقة.')
  expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
  expect(field()).toHaveAttribute('aria-expanded', 'false')
})

it('asks for nothing without a text, and once for a space more', async () => {
  showProducts()
  await type('  ')
  await press('{ArrowDown}')
  await find('a17', 3)
  await type(' ')
  await new Promise((resolve) => setTimeout(resolve, 350))
  expect(asked).toHaveLength(1)
})

it('chooses with a click, then is empty and ready for the next', async () => {
  showProducts()
  await find('a17', 3)
  await userEvent.click(screen.getAllByRole('option')[1])
  expect(selected()).toEqual(['غطاء Galaxy A17'])
  expect(field()).toHaveValue('')
  expect(field()).toHaveFocus()
  expect(options()).toEqual([])
  expect(screen.getByRole('status')).toHaveTextContent('تم الاختيار: غطاء Galaxy A17')
})

// ---- keyboard

it('moves with the arrows, around the ends, and chooses with Enter', async () => {
  showProducts()
  await find('a17', 3)
  await press('{ArrowDown}')
  expect(highlighted()).toContain('Samsung Galaxy A17199')
  expect(screen.getByRole('option', { selected: true })).toHaveTextContent('Samsung Galaxy A17')
  await press('{ArrowUp}')
  expect(highlighted()).toContain('A17 Pro')
  await press('{ArrowDown}{ArrowDown}')
  expect(highlighted()).toContain('غطاء')
  expect(field()).toHaveFocus()
  expect(scrollIntoView).toHaveBeenLastCalledWith({ block: 'nearest' })
  await press('{Enter}')
  expect(selected()).toEqual(['غطاء Galaxy A17'])
  expect(asked).toHaveLength(1)
  expect(onSubmit).not.toHaveBeenCalled()
})

it.each(['{Home}', '{End}', '{ArrowLeft}', '{ArrowRight}'])(
  'goes back to the text with %s',
  async (key) => {
    showProducts()
    await find('a17', 3)
    await press(`{ArrowDown}${key}`)
    expect(highlighted()).toBeNull()
    expect(options()).toHaveLength(3)
  },
)

it('closes with Escape, opens with an arrow, and is emptied by a second Escape', async () => {
  showProducts()
  await find('a17', 3)
  await press('{Escape}')
  expect(options()).toEqual([])
  expect(field()).toHaveValue('a17')
  await press('{ArrowDown}')
  expect(highlighted()).toContain('Samsung Galaxy A17199')
  await press('{Escape}{Escape}')
  expect(field()).toHaveValue('')
  // Now it belongs to whatever is around the field
  const escape = createEvent.keyDown(field(), { key: 'Escape' })
  fireEvent(field(), escape)
  expect(escape.defaultPrevented).toBe(false)
})

it('opens and closes with Alt and the arrows, without a highlight', async () => {
  showProducts()
  await find('a17', 3)
  await press('{Alt>}{ArrowUp}{/Alt}')
  expect(options()).toEqual([])
  await press('{Alt>}{ArrowDown}{/Alt}')
  expect(options()).toHaveLength(3)
  expect(highlighted()).toBeNull()
})

it('closes when Tab leaves', async () => {
  showProducts()
  await find('a17', 3)
  await userEvent.tab()
  expect(screen.getByRole('button', { name: 'حفظ' })).toHaveFocus()
  expect(options()).toEqual([])
})

it('leaves the keys of an input method alone', async () => {
  showProducts()
  await find('a17', 3)
  await press('{ArrowDown}')
  fireEvent.keyDown(field(), { key: 'Enter', isComposing: true })
  fireEvent.keyDown(field(), { key: 'Enter', keyCode: 229 })
  fireEvent.keyDown(field(), { key: 'ArrowDown', isComposing: true })
  expect(selected()).toEqual([])
  expect(highlighted()).toContain('Samsung Galaxy A17199')
})

// ---- answers that come late

it('never shows an older answer over a newer one', async () => {
  showProducts()
  holding = true
  await type('a17')
  await waitFor(() => expect(held).toHaveLength(1))
  await type(' pro')
  await waitFor(() => expect(held).toHaveLength(2))
  await release(1)
  expect(options()).toEqual([expect.stringContaining('A17 Pro')])
  await release(0)
  expect(options()).toEqual([expect.stringContaining('A17 Pro')])
})

it('cancels the request of the text before', async () => {
  showProducts()
  holding = true
  await type('a17')
  await waitFor(() => expect(held).toHaveLength(1))
  const signal = fetchMock.mock.calls[0][1]!.signal!
  expect(signal.aborted).toBe(false)
  await type(' ')
  expect(signal.aborted).toBe(false)
  await type('p')
  expect(signal.aborted).toBe(true)
})

it('does not choose from the list of the text before', async () => {
  showProducts()
  await find('a17', 3)
  holding = true
  await type(' pro')
  // Still the old list
  expect(options()).toHaveLength(3)
  await press('{ArrowDown}')
  expect(highlighted()).toBeNull()
  await press('{Enter}')
  expect(selected()).toEqual([])
  expect(onSubmit).not.toHaveBeenCalled()

  await waitFor(() => expect(held).toHaveLength(1))
  await release(0)
  // The arrow was for this list
  expect(highlighted()).toContain('A17 Pro')
  await press('{Enter}')
  expect(selected()).toEqual(['Samsung Galaxy A17 Pro'])
})

// ---- the barcode scanner

it('chooses the product of a scanned barcode before any results', async () => {
  showProducts()
  await userEvent.click(field())
  await press('6251001{Enter}')
  await waitFor(() => expect(selected()).toEqual(['Samsung Galaxy A17']))
  expect(field()).toHaveValue('')
  expect(field()).toHaveFocus()
  expect(asked).toEqual(['/products?barcode=6251001'])
  expect(onSubmit).not.toHaveBeenCalled()
})

it('chooses the exact barcode even when the list shows others first', async () => {
  products = [product(8, 'سلك 6251001'), a17Case, a17]
  showProducts()
  await find('6251001', 3)
  await press('{Enter}')
  await waitFor(() => expect(selected()).toEqual(['Samsung Galaxy A17']))
})

it.each([
  ['999', 'لا توجد سلعة بالباركود 999.'],
  ['a17', 'لا توجد سلعة بالباركود a17.'],
  ['777', 'السلعة Nokia 105 موقوفة.'],
])('chooses nothing for %s and says why', async (scanned, message) => {
  showProducts()
  await userEvent.click(field())
  await press(`${scanned}{Enter}`)
  expect(await screen.findByRole('alert')).toHaveTextContent(message)
  expect(selected()).toEqual([])
  expect(onSubmit).not.toHaveBeenCalled()
  // The next scan replaces it
  await press('6251001')
  expect(field()).toHaveValue('6251001')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  await press('{Enter}')
  await waitFor(() => expect(selected()).toEqual(['Samsung Galaxy A17']))
})

it('adds a product once when the scanner sends Enter twice', async () => {
  showProducts()
  holding = true
  await userEvent.click(field())
  await press('6251001{Enter}{Enter}')
  await release(0)
  await press('{Enter}')
  expect(selected()).toEqual(['Samsung Galaxy A17'])
  expect(asked).toHaveLength(1)
})

it('loses no barcode when the next one is scanned before the answer', async () => {
  showProducts()
  holding = true
  await userEvent.click(field())
  await press('999{Enter}6251001{Enter}6251')
  await release(1)
  expect(selected()).toEqual(['Samsung Galaxy A17'])
  // The third one is still being typed
  expect(field()).toHaveValue('6251')
  await release(0)
  await press('0011')
  expect(screen.getByRole('alert')).toHaveTextContent('لا توجد سلعة بالباركود 999.')
  await press('{Enter}')
  await release(held.length - 1)
  expect(selected()).toEqual(['Samsung Galaxy A17', 'غطاء Galaxy A17'])
})

it('adds only the clicked product when the barcode answer comes after it', async () => {
  showProducts()
  await find('6251001', 2)
  holding = true
  await press('{Enter}')
  await userEvent.click(screen.getAllByRole('option')[1])
  await release(0)
  expect(selected()).toEqual(['غطاء Galaxy A17'])
})

it('hands the choice to the newest handler', async () => {
  function Invoice() {
    const [items, setItems] = useState<string[]>([])
    return (
      <>
        <ProductPicker onSelect={({ name }) => setItems([...items, name])} />
        <p id="chosen">{items.join(' + ')}</p>
      </>
    )
  }
  render(<Invoice />)
  holding = true
  await userEvent.click(field())
  await press('6251001{Enter}62510011{Enter}')
  await release(0)
  await release(1)
  expect(document.querySelector('#chosen')).toHaveTextContent(
    'Samsung Galaxy A17 + غطاء Galaxy A17',
  )
})

// ---- no connection

it('offers to search again after a failure', async () => {
  fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
  showProducts()
  await type('a17')
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  expect(options()).toEqual([])
  await userEvent.click(screen.getByRole('button', { name: 'إعادة المحاولة' }))
  expect(field()).toHaveFocus()
  await waitFor(() => expect(options()).toHaveLength(3))
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

it('offers to look for the barcode again after a failure', async () => {
  fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
  showProducts()
  await userEvent.click(field())
  await press('6251001{Enter}')
  expect(await screen.findByRole('alert')).toHaveTextContent('تعذر الاتصال بالنظام')
  expect(field()).toHaveValue('6251001')
  await userEvent.click(screen.getByRole('button', { name: 'إعادة المحاولة' }))
  await waitFor(() => expect(selected()).toEqual(['Samsung Galaxy A17']))
  expect(field()).toHaveValue('')
})

it('stops everything when the page closes', async () => {
  holding = true
  const { unmount } = render(<ProductPicker onSelect={onSelect} />)
  await userEvent.click(field())
  await press('6251001{Enter}')
  unmount()
  expect(fetchMock.mock.calls[0][1]!.signal!.aborted).toBe(true)
  await release(0)
  expect(selected()).toEqual([])
})

// ---- the customer

function showCustomers(initial: Customer | null = null) {
  function Invoice() {
    const [customer, setCustomer] = useState(initial)
    return (
      <>
        <CustomerPicker
          value={customer}
          onChange={setCustomer}
          error={!customer && 'اختر الزبون'}
        />
        <p id="chosen">{customer?.id ?? 'لا أحد'}</p>
      </>
    )
  }
  render(<Invoice />)
}

it('keeps the chosen customer in the field, until the user types another', async () => {
  showCustomers()
  expect(field()).toBeInvalid()
  expect(field()).toHaveAccessibleDescription('اختر الزبون')
  await type('سارة')
  const option = await screen.findByRole('option')
  expect(asked).toEqual(['/customers?q=سارة&active=true&size=6'])
  expect(within(option).getByText('078 000 0102')).toBeInTheDocument()
  await press('{ArrowDown}{Enter}')
  expect(field()).toHaveValue('سارة حداد، 0780000102')
  expect(document.querySelector('#chosen')).toHaveTextContent('2')
  expect(screen.queryByRole('listbox')).not.toBeInTheDocument()

  // The whole name is marked, so the next key replaces it
  await press('خ')
  expect(field()).toHaveValue('خ')
  expect(document.querySelector('#chosen')).toHaveTextContent('لا أحد')
})

it('never offers a stopped customer', async () => {
  showCustomers()
  await find('سارة', 1)
  expect(options()).toEqual([expect.stringContaining('سارة حداد')])
  await userEvent.clear(field())
  await find('سارة قاسم', 0)
  expect(screen.getByRole('status')).toHaveTextContent('لا يوجد زبون مطابق.')
})

it('shows a customer that was chosen before, ready to be replaced', async () => {
  showCustomers(sara)
  expect(field()).toHaveValue('سارة حداد، 0780000102')
  await userEvent.tab()
  expect(field().selectionStart).toBe(0)
  expect(field().selectionEnd).toBe(field().value.length)
  await press('{Enter}')
  expect(asked).toEqual([])
})
