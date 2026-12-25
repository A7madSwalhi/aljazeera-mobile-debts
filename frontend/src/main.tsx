import { lazy, StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { createBrowserRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import './index.css'
import { onUnauthorized } from './api/client.ts'
import { createRoutes, LOGIN_PATH } from './routes.tsx'
import { sectionGroups } from './sections.ts'

// `DEV` is false in the production build, which removes the page and its code
const Showcase =
  import.meta.env.DEV && window.location.pathname === '/dev/components'
    ? lazy(() => import('./dev/Showcase.tsx'))
    : null

const router = createBrowserRouter(createRoutes(sectionGroups))
onUnauthorized(() => void router.navigate(LOGIN_PATH))

createRoot(document.getElementById('root')!).render(
  <StrictMode>{Showcase ? <Showcase /> : <RouterProvider router={router} />}</StrictMode>,
)
