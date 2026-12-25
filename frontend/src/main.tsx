import { lazy, StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { createBrowserRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import './index.css'
import { createRoutes } from './routes.tsx'
import { sectionGroups } from './sections.ts'
import { openLoginWithoutSession, openPasswordChangeWhenRequired } from './session.ts'

// `DEV` is false in the production build, which removes the page and its code
const Showcase =
  import.meta.env.DEV && window.location.pathname === '/dev/components'
    ? lazy(() => import('./dev/Showcase.tsx'))
    : null

const router = createBrowserRouter(createRoutes(sectionGroups))
openLoginWithoutSession(router)
openPasswordChangeWhenRequired(router)

createRoot(document.getElementById('root')!).render(
  <StrictMode>{Showcase ? <Showcase /> : <RouterProvider router={router} />}</StrictMode>,
)
