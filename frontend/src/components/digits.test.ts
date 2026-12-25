import { expect, it } from 'vitest'
import { toAmountText, toLatinDigits } from './digits.ts'

it.each([
  ['١٥٠٫٥', '150.5'],
  ['٠١٢٣٤٥٦٧٨٩', '0123456789'],
  ['150.5', '150.5'],
  ['١5٠.٥', '150.5'],
  ['٠٫٠٠١', '0.001'],
  ['١٥٠٫', '150.'],
  ['٫٥', '.5'],
  ['  ١٥٠ ', '150'],
  ['\u200f١٥٠٫٥\u200e', '150.5'],
  // أطول من دقة float: يبقى النص كما كُتب
  ['١٢٣٤٥٦٧٨٩٠١٢٣٤٥٦٧٨٩٫١٢٣', '1234567890123456789.123'],
  ['', ''],
])('converts amount %j to %j', (typed, expected) => {
  expect(toAmountText(typed)).toBe(expected)
})

it.each(['١٥٠،٥', '1,500', 'abc', '-٥', '1.2.3'])(
  'leaves what is not a plain amount for validation to refuse: %j',
  (typed) => {
    expect(toAmountText(typed)).toBe(toLatinDigits(typed))
  },
)

it('keeps spaces and other text around phone digits', () => {
  expect(toLatinDigits('٠٧٩ ٠٠٠ ٠١٠٣')).toBe('079 000 0103')
  expect(toLatinDigits('شارع ٥')).toBe('شارع 5')
})
