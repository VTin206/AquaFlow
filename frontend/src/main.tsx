import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { createBrowserRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { App } from './app/App'
import { installPaletteVars } from './app/palette'
import { AppProviders } from './app/providers'
import { installTypographyVars } from './app/typography'
import { ErrorBoundary } from './app/ErrorBoundary'
import { RethrowRouteError } from './app/RethrowRouteError'
import './styles/global.css'
import './styles/print.css'

installPaletteVars()
installTypographyVars()

// Router dạng data router để trang có thể chặn việc rời đi khi còn thay đổi chưa lưu (LeaveGuard); các route vẫn khai báo trong App.
const router = createBrowserRouter([{ path: '*', element: <App />, ErrorBoundary: RethrowRouteError }])

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <ErrorBoundary>
      <AppProviders>
        <RouterProvider router={router} />
      </AppProviders>
    </ErrorBoundary>
  </StrictMode>,
)
