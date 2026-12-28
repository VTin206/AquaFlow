// @vitest-environment jsdom
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { App } from 'antd'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router'
import { StaffAccountsPage } from './StaffAccountsPage'
import { staffApi, type StaffAccount } from './staffApi'

vi.mock('./useAuth', () => ({ useAuth: () => ({ user: { email: 'admin@test' } }) }))
vi.mock('./staffApi', () => ({ staffApi: { list: vi.fn(), create: vi.fn(), update: vi.fn(), password: vi.fn() } }))

const accounts: StaffAccount[] = [
  { id: 1, fullName: 'Nguyễn Bán', email: 'ban@test', phone: '0901111111', role: 'SALES_STAFF', status: 'ACTIVE' },
  { id: 2, fullName: 'Trần Giao', email: 'giao@test', phone: '0902222222', role: 'DELIVERY_STAFF', status: 'ACTIVE' },
  { id: 3, fullName: 'Lê Nghỉ', email: 'nghi@test', phone: null, role: 'DELIVERY_STAFF', status: 'INACTIVE' },
]

beforeEach(() => {
  vi.clearAllMocks()
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    },
  )
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: vi.fn(() => ({ matches: false, addListener() {}, removeListener() {}, addEventListener() {}, removeEventListener() {} })),
  })
  vi.mocked(staffApi.list).mockResolvedValue(accounts)
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function renderPage() {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <MemoryRouter>
        <App>
          <StaffAccountsPage />
        </App>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

test('lọc nhân viên theo trạng thái và tìm theo tên/số điện thoại, không còn lọc theo vai trò', async () => {
  renderPage()
  expect(await screen.findByText('Nguyễn Bán')).toBeTruthy()
  expect(screen.queryByLabelText('Vai trò')).toBeNull()
  expect(screen.getByText('Trần Giao')).toBeTruthy()
  expect(screen.getByText('Lê Nghỉ')).toBeTruthy()
  fireEvent.mouseDown(screen.getByLabelText('Trạng thái tài khoản'))
  fireEvent.click(await screen.findByTitle('Đã khóa'))
  await waitFor(() => expect(screen.queryByText('Nguyễn Bán')).toBeNull())
  expect(screen.getByText('Lê Nghỉ')).toBeTruthy()
  fireEvent.mouseDown(screen.getByLabelText('Trạng thái tài khoản'))
  fireEvent.click((await screen.findAllByTitle('Mọi trạng thái')).at(-1)!)
  expect(await screen.findByText('Nguyễn Bán')).toBeTruthy()
  expect(screen.getByText('Lê Nghỉ')).toBeTruthy()
  fireEvent.change(screen.getByLabelText('Tìm nhân viên'), { target: { value: '0902' } })
  await waitFor(() => expect(screen.queryByText('Lê Nghỉ')).toBeNull())
  expect(screen.getByText('Trần Giao')).toBeTruthy()
})

test('tạo nhân viên bán hàng sau khi nhập đúng mật khẩu xác nhận', async () => {
  renderPage()
  await screen.findByText('Nguyễn Bán')
  fireEvent.click(screen.getByRole('button', { name: 'Thêm nhân viên' }))
  fireEvent.change(screen.getByLabelText('Họ tên'), { target: { value: 'Lê An' } })
  fireEvent.change(screen.getByLabelText('Email đăng nhập'), { target: { value: 'an@example.test' } })
  const password = 'test-only-password'
  fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: password } })
  fireEvent.change(screen.getByLabelText('Nhập lại mật khẩu'), { target: { value: 'mismatch' } })
  fireEvent.click(screen.getByRole('button', { name: 'Lưu' }))
  expect(await screen.findByText('Mật khẩu nhập lại chưa khớp.')).toBeTruthy()
  expect(staffApi.create).not.toHaveBeenCalled()
  fireEvent.change(screen.getByLabelText('Nhập lại mật khẩu'), { target: { value: password } })
  fireEvent.click(screen.getByRole('button', { name: 'Lưu' }))
  await waitFor(() => expect(staffApi.create).toHaveBeenCalledTimes(1))
  expect(staffApi.create).toHaveBeenCalledWith(
    expect.objectContaining({
      fullName: 'Lê An',
      email: 'an@example.test',
      password,
    }),
  )
})

test('đặt lại mật khẩu chỉ sau khi admin xác nhận', async () => {
  renderPage()
  fireEvent.click(await screen.findByRole('button', { name: 'Xem chi tiết Nguyễn Bán' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Đặt mật khẩu' }))
  const password = 'test-only-password'
  fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: password } })
  fireEvent.change(screen.getByLabelText('Nhập lại mật khẩu'), { target: { value: password } })
  fireEvent.click(screen.getByRole('button', { name: 'Lưu' }))
  expect(await screen.findByText(/Mật khẩu cũ hết hiệu lực ngay/)).toBeTruthy()
  expect(staffApi.password).not.toHaveBeenCalled()
  fireEvent.click(screen.getAllByRole('button', { name: 'Đặt mật khẩu' }).at(-1)!)
  await waitFor(() => expect(staffApi.password).toHaveBeenCalledWith(1, password))
})

test('lưu hồ sơ chỉ gửi họ tên, điện thoại và trạng thái', async () => {
  renderPage()
  fireEvent.click(await screen.findByRole('button', { name: 'Xem chi tiết Nguyễn Bán' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Sửa / khóa' }))
  fireEvent.change(screen.getByLabelText('Họ tên'), { target: { value: 'Nguyễn An' } })
  fireEvent.click(screen.getByRole('button', { name: 'Lưu' }))
  await waitFor(() =>
    expect(staffApi.update).toHaveBeenCalledWith(1, {
      fullName: 'Nguyễn An',
      phone: '0901111111',
      status: 'ACTIVE',
    }),
  )
})
