import { afterEach, expect, it, vi } from 'vitest'
import { formatDate, formatMoment, todayInShop } from './shop-date.ts'

afterEach(() => vi.useRealTimers())

it.each([
  ['2026-12-26T20:59:59Z', '2026-12-26'],
  ['2026-12-26T21:00:00Z', '2026-12-27'],
  ['2027-01-05T08:00:00Z', '2027-01-05'],
])('at %s the day in Amman is %s', (now, today) => {
  vi.useFakeTimers({ now: new Date(now) })
  expect(todayInShop()).toBe(today)
})

it('shows the day first', () => {
  expect(formatDate('2026-12-05')).toBe('05/12/2026')
})

it('shows a moment on the day and at the time of Amman', () => {
  expect(formatMoment('2026-12-25T11:10:00Z')).toBe('25/12/2026، 14:10')
  expect(formatMoment('2026-12-25T21:05:30.123456Z')).toBe('26/12/2026، 00:05')
})
