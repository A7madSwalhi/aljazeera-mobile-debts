import { expect, it } from 'vitest'
import { noFilters, readFilters, readPage, toAddress } from './invoice-filters.ts'

const read = (address: string) => readFilters(new URLSearchParams(address))

it('writes only what is in use, and reads the same back', () => {
  expect(toAddress(noFilters).toString()).toBe('')
  const filters = { q: '1,250.5 & محمد', from: '2026-11-01', to: '', status: 'PAID' }
  const address = toAddress(filters, 2)
  expect([...address.keys()]).toEqual(['q', 'from', 'status', 'page'])
  expect(read(address.toString())).toEqual(filters)
  expect(readPage(address)).toBe(2)
  expect(address.get('page')).toBe('3')
})

it('ignores what the page could not have written', () => {
  expect(read('from=yesterday&to=2026&status=LATE&other=1')).toEqual(noFilters)
  for (const page of ['', '0', '-1', '1.5', 'x', '99999999'])
    expect(readPage(new URLSearchParams({ page }))).toBe(0)
})
