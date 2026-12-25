/** The address of the small photo. Another photo has another address, so it shows at once. */
export const thumbnailUrl = (id: number, image: string) =>
  `/api/products/${id}/image?size=thumb&v=${encodeURIComponent(image)}`

const MAX_BYTES = 5 * 1024 * 1024

/** The first bytes of JPEG, PNG and WebP, which has its size in the middle. */
const beginnings = [/^ffd8ff/, /^89504e470d0a1a0a/, /^52494646.{8}57454250/]

/** The same messages as ImageProcessor.java. The server decides. */
export const BROKEN_PHOTO = 'تعذر فتح الصورة لأنها تالفة أو غير مكتملة. اختر صورة أخرى'

/** By the first bytes, because the name and the type of a file can be wrong. */
export async function checkPhoto(file: Blob) {
  if (file.size > MAX_BYTES) return 'حجم الصورة أكبر من 5 ميجابايت'
  const start = new Uint8Array(await file.slice(0, 12).arrayBuffer())
  const hex = Array.from(start, (byte) => byte.toString(16).padStart(2, '0')).join('')
  if (!beginnings.some((beginning) => beginning.test(hex)))
    return 'اختر صورة بصيغة JPG أو PNG أو WebP'
}
