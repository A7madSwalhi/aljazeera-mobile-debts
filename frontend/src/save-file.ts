import type { DownloadedFile } from './api/client.ts'

/** Hands a file to the browser, which saves it as any other download. */
export function saveFile({ name, content }: DownloadedFile) {
  const link = document.createElement('a')
  link.href = URL.createObjectURL(content)
  link.download = name
  link.click()
  // Safari reads the file a moment after the click
  setTimeout(() => URL.revokeObjectURL(link.href), 60_000)
}
