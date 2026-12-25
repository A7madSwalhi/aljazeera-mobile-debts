import { render, screen } from '@testing-library/react'
import { expect, it } from 'vitest'
import { App } from './App.tsx'

it('shows the shop name', () => {
  render(<App />)
  expect(screen.getByRole('heading', { name: 'الجزيرة موبيل' })).toBeInTheDocument()
})
