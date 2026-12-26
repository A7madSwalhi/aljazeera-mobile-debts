import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  changePeriod,
  checkFilters,
  isFiltered,
  needsCustomer,
  readFilters,
  toPdfRequest,
  toRequest,
  toSearch,
  withoutFilters,
} from './report-filters.ts'

const read = (search: string) => readFilters(search, 'customers')
const all = withoutFilters('customers')

describe('the address', () => {
  it('has only what is chosen', () => {
    expect(toSearch(all)).toBe('?report=customers')
    expect(toSearch({ ...all, amount: '100', page: 3 })).toBe('?report=customers&amount=100&page=3')
  })

  it.each([
    '?report=customers&period=BETWEEN&from=2026-11-01&to=2026-11-30&count=1&amount=5.5&basis=TOTAL&status=LATE&page=2',
    '?report=invoices&period=MONTH&customerId=5&amount=5.5&basis=TOTAL&status=DISCOUNTED',
    '?report=collection&period=YEAR&customerId=5&amount=5.5&method=CLIQ&page=12',
    '?report=ageing&customerId=5&amount=5.5&page=2',
    '?report=customer-details&period=BETWEEN&from=2026-11-01&to=2026-11-30&customerId=5&page=2',
  ])('gives back every filter of %s', (search) => {
    expect(toSearch(read(search))).toBe(search)
  })

  it('leaves out the filters of another report', () => {
    const filters = read('?report=customers&period=YEAR&count=1&amount=5&status=LATE')
    expect(toSearch({ ...filters, report: 'collection' })).toBe(
      '?report=collection&period=YEAR&amount=5',
    )
    expect(toSearch({ ...filters, report: 'ageing' })).toBe('?report=ageing&amount=5')
    expect(toSearch(read('?period=YEAR&from=2026-01-01&method=CASH'))).toBe(
      '?report=customers&period=YEAR',
    )
  })

  it.each([
    '',
    '?',
    '?report=profits',
    '?report=toString&period=SOON&basis=x&status=paid&page=0',
    '?page=-1',
    '?page=1.5',
    '?page=99999999999&customerId=5',
    '?%E0%A4%A',
  ])('takes the usual choices for the broken %s', (search) => {
    expect(read(search)).toEqual(all)
  })

  it.each(['0', '-5', 'x', '5.0', '1234567890123456789'])('knows no customer %s', (id) => {
    expect(read(`?report=invoices&customerId=${id}`).customerId).toBe('')
  })

  it.each(['2026-02-30', '2026-13-01', '01/11/2026', '0000-01-01', '+12026-01-01', 'x'])(
    'has no day %s, and says so',
    (day) => {
      const filters = read(`?period=BETWEEN&to=2026-12-01&from=${encodeURIComponent(day)}`)
      expect(filters.from).toBe('')
      expect(checkFilters(filters)).toEqual({ from: 'اختر تاريخ البداية' })
    },
  )

  it('starts with the first report that is open to the reader', () => {
    expect(readFilters('?period=YEAR', 'collection')).toMatchObject({
      report: 'collection',
      period: 'YEAR',
    })
  })
})

it('asks the server for its own page numbers and names', () => {
  expect(toRequest(read('?report=invoices&customerId=5&amount=٥٫٥&page=3'))).toBe(
    '/api/reports/invoices?customerId=5&amount=5.5&page=2',
  )
  expect(toRequest(all)).toBe('/api/reports/customers?page=0')
})

it('asks for the file with the same filters, and with all the pages', () => {
  expect(toPdfRequest(read('?report=invoices&customerId=5&amount=٥٫٥&page=3'))).toBe(
    '/api/reports/invoices.pdf?customerId=5&amount=5.5',
  )
  expect(toPdfRequest(all)).toBe('/api/reports/customers.pdf?')
})

it('is filtered by a filter, and not by a page or a report', () => {
  expect(isFiltered({ ...withoutFilters('invoices'), page: 4 })).toBe(false)
  expect(isFiltered({ ...all, status: 'OPEN' })).toBe(true)
  expect(isFiltered({ ...all, basis: 'TOTAL' })).toBe(true)
})

it('needs a customer for the details only', () => {
  expect(needsCustomer(withoutFilters('customer-details'))).toBe(true)
  expect(needsCustomer(read('?report=customer-details&customerId=5'))).toBe(false)
  expect(needsCustomer(withoutFilters('ageing'))).toBe(false)
  // No broken period is left behind by another report
  expect(checkFilters(read('?report=ageing&period=BETWEEN'))).toEqual({})
})

describe('checks', () => {
  const between = (from: string, to: string) =>
    checkFilters({ ...all, period: 'BETWEEN', from, to })

  it('takes one day and refuses a start after the end', () => {
    expect(between('2026-12-01', '2026-12-01')).toEqual({})
    expect(between('2026-12-02', '2026-12-01')).toEqual({
      from: 'اختر تاريخ بداية قبل تاريخ النهاية',
    })
    expect(between('', '')).toEqual({ from: 'اختر تاريخ البداية', to: 'اختر تاريخ النهاية' })
  })

  it('leaves the days of another period alone', () => {
    expect(checkFilters({ ...all, period: 'MONTH' })).toEqual({})
  })

  it.each(['', '0', '100', '0.001', '999999999.999'])('takes the amount "%s"', (amount) => {
    expect(checkFilters({ ...all, amount })).toEqual({})
  })
  it.each(['-1', '1.', '1.2345', '1e3', '1234567890', 'x'])('refuses the amount %s', (amount) => {
    expect(Object.keys(checkFilters({ ...all, amount }))).toEqual(['amount'])
  })
  it.each(['-1', '1.5', '1234567890', 'x'])('refuses the count %s', (count) => {
    expect(Object.keys(checkFilters({ ...all, count }))).toEqual(['count'])
  })
})

describe('between two days', () => {
  beforeEach(() => void vi.useFakeTimers())
  afterEach(() => void vi.useRealTimers())

  it('starts with this month in the shop', () => {
    // 01/01 in Amman, and still 31/12 in UTC
    vi.setSystemTime('2026-12-31T21:30:00Z')
    expect(changePeriod(all, 'BETWEEN')).toMatchObject({ from: '2027-01-01', to: '2027-01-01' })
    vi.setSystemTime('2026-12-25T10:00:00Z')
    expect(changePeriod(all, 'BETWEEN')).toMatchObject({ from: '2026-12-01', to: '2026-12-25' })
  })
})
