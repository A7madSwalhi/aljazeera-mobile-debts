import { lazy, StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import { App } from './App.tsx'

// `DEV` is false in the production build, which removes the page and its code
const Showcase =
  import.meta.env.DEV && window.location.pathname === '/dev/components'
    ? lazy(() => import('./dev/Showcase.tsx'))
    : null

createRoot(document.getElementById('root')!).render(
  <StrictMode>{Showcase ? <Showcase /> : <App />}</StrictMode>,
)
