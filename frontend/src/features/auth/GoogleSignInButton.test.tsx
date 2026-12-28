// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App } from 'antd'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { GoogleSignInButton } from './GoogleSignInButton'
import { authService } from './authService'
import { loadGoogleIdentity, type GoogleIdentity } from './googleIdentity'

vi.mock('./authService', () => ({ authService: { googleSettings: vi.fn() } }))
vi.mock('./googleIdentity', () => ({ loadGoogleIdentity: vi.fn() }))

const google = { initialize: vi.fn(), renderButton: vi.fn() } satisfies GoogleIdentity

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(loadGoogleIdentity).mockResolvedValue(google)
})
afterEach(cleanup)

function show(onCredential = vi.fn(), busy = false) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <App>
        <GoogleSignInButton onCredential={onCredential} busy={busy} />
      </App>
    </QueryClientProvider>,
  )
  return onCredential
}

test('renders the official Google button with the store client id and passes the ID token on', async () => {
  vi.mocked(authService.googleSettings).mockResolvedValue({ enabled: true, clientId: 'shop.apps.googleusercontent.com' })
  const onCredential = show()
  await waitFor(() => expect(google.renderButton).toHaveBeenCalledTimes(1))
  expect(google.initialize).toHaveBeenCalledWith(
    expect.objectContaining({ client_id: 'shop.apps.googleusercontent.com', ux_mode: 'popup' }),
  )
  expect(google.renderButton).toHaveBeenCalledWith(
    screen.getByTestId('google-signin'),
    expect.objectContaining({ text: 'signin_with', locale: 'vi' }),
  )
  const { callback } = google.initialize.mock.calls[0][0]
  callback({ credential: 'google-id-token' })
  expect(onCredential).toHaveBeenCalledWith('google-id-token')
})

test('explains when the store has not enabled Google sign-in', async () => {
  vi.mocked(authService.googleSettings).mockResolvedValue({ enabled: false })
  show()
  const button = await screen.findByRole('button', { name: /Đăng nhập bằng Google/ })
  await waitFor(() => expect(button.classList.contains('ant-btn-loading')).toBe(false))
  fireEvent.click(button)
  expect(await screen.findByText('Cửa hàng chưa bật đăng nhập bằng Google.')).toBeTruthy()
  expect(loadGoogleIdentity).not.toHaveBeenCalled()
})

test('falls back to a plain button when the Google library cannot load', async () => {
  vi.mocked(authService.googleSettings).mockResolvedValue({ enabled: true, clientId: 'shop.apps.googleusercontent.com' })
  vi.mocked(loadGoogleIdentity).mockRejectedValue(new Error('offline'))
  show()
  await waitFor(() => expect(loadGoogleIdentity).toHaveBeenCalled())
  await waitFor(() => expect(screen.queryByTestId('google-signin')).toBeNull())
  fireEvent.click(screen.getByRole('button', { name: /Đăng nhập bằng Google/ }))
  expect(await screen.findByText('Không tải được Google. Kiểm tra kết nối mạng rồi thử lại.')).toBeTruthy()
})

test('locks the Google button while a sign-in is in progress', async () => {
  vi.mocked(authService.googleSettings).mockResolvedValue({ enabled: true, clientId: 'shop.apps.googleusercontent.com' })
  show(vi.fn(), true)
  const container = await screen.findByTestId('google-signin')
  expect(container.classList.contains('is-busy')).toBe(true)
  expect(container.getAttribute('aria-busy')).toBe('true')
})

// Google bỏ qua cú bấm khi nút của họ trong suốt hoặc bị che (#233): không đặt nút khác cùng chỗ.
test('keeps the official Google button uncovered', async () => {
  vi.mocked(authService.googleSettings).mockResolvedValue({ enabled: true, clientId: 'shop.apps.googleusercontent.com' })
  show()
  await waitFor(() => expect(google.renderButton).toHaveBeenCalledTimes(1))
  expect(screen.queryByRole('button', { name: /Đăng nhập bằng Google/, hidden: true })).toBeNull()
})
