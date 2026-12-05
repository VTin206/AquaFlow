// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { App } from 'antd'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { ShopAccountPage } from './ShopAccountPage'

const auth = vi.hoisted(() => ({
  isAuthenticated: false,
  user: null,
  login: vi.fn(),
  loginWithGoogle: vi.fn(),
  logout: vi.fn(),
  updateProfile: vi.fn(),
}))
vi.mock('@/features/auth/useAuth', () => ({ useAuth: () => auth }))
vi.mock('@/features/auth/useStaff', () => ({ useStaff: () => undefined }))
vi.mock('@/features/auth/devAccounts', () => ({ devAccounts: [] }))
// Nút thật của Google cần thư viện ngoài; ở đây giả lập việc Google trả ID token khi khách chọn tài khoản.
vi.mock('@/features/auth/GoogleSignInButton', () => ({
  GoogleSignInButton: ({ onCredential, busy }: { onCredential: (credential: string) => void; busy?: boolean }) => (
    <button type="button" disabled={busy} onClick={() => onCredential('google-id-token')}>
      Chọn tài khoản Google
    </button>
  ),
}))

beforeEach(() => {
  vi.clearAllMocks()
  vi.stubGlobal(
    'matchMedia',
    vi.fn(() => ({
      matches: false,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    })),
  )
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const showLogin = () =>
  render(
    <App>
      <MemoryRouter>
        <ShopAccountPage />
      </MemoryRouter>
    </App>,
  )

test('signs in with the Google ID token', async () => {
  auth.loginWithGoogle.mockResolvedValue(undefined)
  showLogin()
  fireEvent.click(screen.getByRole('button', { name: 'Chọn tài khoản Google' }))
  await waitFor(() => expect(auth.loginWithGoogle).toHaveBeenCalledWith('google-id-token'))
  expect(await screen.findByText('Đăng nhập thành công.')).toBeTruthy()
  expect(auth.login).not.toHaveBeenCalled()
})

test('shows why a Google sign-in was refused and lets the customer try again', async () => {
  auth.loginWithGoogle.mockRejectedValueOnce(new Error('Tài khoản nhân viên đăng nhập bằng email và mật khẩu.'))
  showLogin()
  const google = screen.getByRole<HTMLButtonElement>('button', { name: 'Chọn tài khoản Google' })
  fireEvent.click(google)
  expect(await screen.findByText('Tài khoản nhân viên đăng nhập bằng email và mật khẩu.')).toBeTruthy()
  await waitFor(() => expect(google.disabled).toBe(false))
})
