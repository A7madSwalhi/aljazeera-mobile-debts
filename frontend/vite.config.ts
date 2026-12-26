import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    proxy: { '/api': 'http://localhost:8080' },
  },
  test: {
    environment: 'jsdom',
    // The tests in e2e/ belong to Playwright
    include: ['src/**/*.test.{ts,tsx}'],
    setupFiles: './src/test-setup.ts',
    // Vitest empties CSS files by default, even when a test reads one as text
    css: { include: [/\?raw$/] },
  },
})
