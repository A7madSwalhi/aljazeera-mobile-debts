import { expect, it } from 'vitest'
import { checkPhoto, thumbnailUrl } from './product-photo.ts'

const file = (start: string, size = 20, type = 'image/jpeg') => {
  const bytes = new Uint8Array(size)
  bytes.set(Array.from(start, (letter) => letter.charCodeAt(0)))
  return new File([bytes], 'photo.jpg', { type })
}
const MB = 1024 * 1024

it.each(['\xff\xd8\xff\xe1', '\x89PNG\r\n\x1a\n', 'RIFF\x0a\x0d\0\0WEBPVP8 '])(
  'accepts %j whatever its type says',
  async (start) => {
    expect(await checkPhoto(file(start, 5 * MB, ''))).toBeUndefined()
  },
)

// TC-22
it.each(['', '<html>', 'GIF89a', 'RIFF\0\0\0\0WAVE', ' \xff\xd8\xff', '%PDF-1.7'])(
  'refuses %j in a jpg file',
  async (start) => {
    expect(await checkPhoto(file(start))).toBe('اختر صورة بصيغة JPG أو PNG أو WebP')
  },
)

it('refuses one byte more than 5 MB', async () => {
  expect(await checkPhoto(file('\xff\xd8\xff', 5 * MB + 1))).toBe('حجم الصورة أكبر من 5 ميجابايت')
})

it('gives another photo another address', () => {
  expect(thumbnailUrl(7, 'a b.jpg')).toBe('/api/products/7/image?size=thumb&v=a%20b.jpg')
})
