import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { saveFile } from '../save-file.ts'
import { ReportDownload } from './ReportDownload.tsx'

vi.mock('../save-file.ts', () => ({ saveFile: vi.fn() }))

const PATH = '/api/reports/customers.pdf?period=MONTH'
const fetchMock = vi.fn<typeof fetch>()
let answer: (response: Response) => void

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(() => new Promise((resolve) => (answer = resolve)))
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
  vi.mocked(saveFile).mockReset()
})

const button = () => screen.getByRole('button', { name: 'تنزيل PDF للطباعة' })
const pdf = () =>
  new Response('%PDF', {
    headers: { 'Content-Disposition': "attachment; filename*=UTF-8''report.pdf" },
  })

it('downloads once with the keyboard, and keeps the focus', async () => {
  render(<ReportDownload path={PATH} disabled={false} />)
  await userEvent.tab()
  await userEvent.keyboard('{Enter}')
  expect(screen.getByText('جارٍ تجهيز الملف…')).toBeInTheDocument()
  expect(button()).toHaveAttribute('aria-busy', 'true')
  await userEvent.keyboard('{Enter}')
  expect(fetchMock).toHaveBeenCalledTimes(1)
  expect(fetchMock.mock.calls[0][0]).toBe(PATH)

  await act(async () => answer(pdf()))
  expect(await screen.findByText('نُزّل الملف.')).toBeInTheDocument()
  expect(saveFile).toHaveBeenCalledWith(expect.objectContaining({ name: 'report.pdf' }))
  expect(button()).toHaveFocus()
  expect(button()).not.toHaveAttribute('aria-busy')
})

it('says why there is no file, until the next try', async () => {
  render(<ReportDownload path={PATH} disabled={false} />)
  await userEvent.click(button())
  await act(async () =>
    answer(
      Response.json(
        { code: 'REPORT_TOO_LONG', detail: 'في هذا التقرير 9000 سطر' },
        { status: 422 },
      ),
    ),
  )
  expect(await screen.findByRole('alert')).toHaveTextContent('في هذا التقرير 9000 سطر')
  expect(saveFile).not.toHaveBeenCalled()
  await userEvent.click(button())
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(screen.getByText('جارٍ تجهيز الملف…')).toBeInTheDocument()
})

it('stops when the page is closed', async () => {
  const { unmount } = render(<ReportDownload path={PATH} disabled={false} />)
  await userEvent.click(button())
  const { signal } = fetchMock.mock.calls[0][1]!
  unmount()
  expect(signal!.aborted).toBe(true)
  await waitFor(() => expect(saveFile).not.toHaveBeenCalled())
})

it('does nothing when there is nothing to print', async () => {
  render(<ReportDownload path={PATH} disabled />)
  await userEvent.click(button())
  expect(button()).toBeDisabled()
  expect(fetchMock).not.toHaveBeenCalled()
})
