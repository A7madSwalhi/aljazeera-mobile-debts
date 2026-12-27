import { act, render, screen } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { BackupStatus } from '../backups.ts'
import { APP_ROUTE, type CurrentUser } from '../session.ts'
import { BackupWarning } from './BackupWarning.tsx'

const fetchMock = vi.fn<typeof fetch>()
let status: BackupStatus

beforeEach(() => {
  status = {
    lastSuccessAt: '2026-12-24T20:00:00Z',
    problem: 'LAST_FAILED',
    reason: 'القرص ممتلئ',
  }
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockImplementation(async () => Response.json(status))
})
afterEach(() => {
  vi.unstubAllGlobals()
  fetchMock.mockReset()
})

async function open(role: CurrentUser['role'], path = '/') {
  const router = createMemoryRouter(
    [
      {
        id: APP_ROUTE,
        path: '*',
        loader: () => ({ role, permissions: [] }),
        element: (
          <>
            <BackupWarning />
            <h1>صفحة</h1>
          </>
        ),
      },
    ],
    { initialEntries: [path] },
  )
  render(<RouterProvider router={router} />)
  await screen.findByRole('heading')
  return router
}

it('tells an ADMIN on any page what is wrong, and where to look', async () => {
  await open('ADMIN')
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'فشلت آخر نسخة احتياطية: القرص ممتلئ. آخر نسخة ناجحة: 24/12/2026، 23:00.',
  )
  expect(screen.getByRole('link')).toHaveAttribute('href', '/settings')
})

it('says when the copies no longer leave the computer', async () => {
  status = { ...status, problem: 'NOT_COPIED', reason: null }
  await open('ADMIN')
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'مر يومان أو أكثر دون نسخ البيانات خارج جهاز المحل. تأكد أن الفلاشة موصولة به.',
  )
})

it('goes away with the next page once a copy succeeded', async () => {
  status = { ...status, problem: 'TOO_OLD', reason: null }
  const router = await open('ADMIN')
  expect(await screen.findByRole('alert')).toHaveTextContent('مر يومان أو أكثر')
  status = { ...status, problem: null }
  await act(() => router.navigate('/customers'))
  await vi.waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
})

it.each(['VIEWER', 'CUSTOM'] as const)('asks nothing for %s', async (role) => {
  await open(role)
  expect(fetchMock).not.toHaveBeenCalled()
})

it('leaves the settings to show it themselves', async () => {
  await open('ADMIN', '/settings')
  expect(fetchMock).not.toHaveBeenCalled()
})

it('stays silent when the system does not answer', async () => {
  fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
  await open('ADMIN')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})
