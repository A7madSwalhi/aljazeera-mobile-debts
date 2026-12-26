import { expect, it } from 'vitest'
import { noFilters, readFilters, readPage, toAddress } from './invoice-filters.ts'

const read = (address: string) => readFilters(new URLSearchParams(address))

it('writes only what is in use, and reads the same back', () => {
  expect(toAddress(noFilters).toString()).toBe('')
  const filters = {
    q: '1,250.5 & محمد',
    status: 'PAID',
    period: 'BETWEEN',
    from: '2026-11-01',
    to: '2026-12-01',
  }
  const address = toAddress(filters, 2)
  expect([...address.keys()]).toEqual(['q', 'status', 'period', 'from', 'to', 'page'])
  expect(read(address.toString())).toEqual(filters)
  expect(readPage(address)).toBe(2)
  expect(address.get('page')).toBe('3')
})

it('ignores what the page could not have written', () => {
  expect(read('period=WEEK&status=LATE&other=1')).toEqual(noFilters)
  // The days belong to the period between them
  expect(read('from=2026-11-01&to=2026-12-01')).toEqual(noFilters)
  expect(read('period=BETWEEN&from=yesterday&to=2026')).toEqual({ ...noFilters, period: 'BETWEEN' })
  const left = { ...noFilters, period: 'TODAY', from: '2026-11-01', to: '2026-12-01' }
  expect(toAddress(left).toString()).toBe('period=TODAY')
  for (const page of ['', '0', '-1', '1.5', 'x', '99999999'])
    expect(readPage(new URLSearchParams({ page }))).toBe(0)
})
