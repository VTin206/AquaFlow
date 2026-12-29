// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { App } from 'antd'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import type { Customer } from '../types'
import { CustomerDrawer } from './CustomerDrawer'

const mocks = vi.hoisted(() => ({ role: 'ADMIN', customer: undefined as unknown, orders: [] as unknown[], lock: vi.fn(), remove: vi.fn() }))
vi.mock('@/features/auth/useStaff', () => ({ useStaff: () => ({ name: 'Chủ', role: mocks.role, roleName: '' }) }))
vi.mock('../useCustomers', () => ({
  useCustomer: () => ({ data: mocks.customer }),
  useDeactivateCustomer: () => ({ isPending: false, mutateAsync: vi.fn() }),
  useLockCustomerAccount: () => ({ isPending: false, mutateAsync: mocks.lock }),
  useDeleteCustomerAccount: () => ({ isPending: false, mutateAsync: mocks.remove }),
}))
vi.mock('@/features/orders/orderData', () => ({ useCustomerOrders: () => ({ data: mocks.orders, isPending: false, isSuccess: true }) }))
vi.mock('@/features/orders/useOrderIntake', () => ({ useIntakeAddresses: () => ({ addresses: [], isError: false }) }))
vi.mock('@/features/orders/components/OrderDetails', () => ({ OrderDetails: () => null }))
vi.mock('@/features/live/LiveCustomerAddresses', () => ({ LiveCustomerAddresses: () => null }))
vi.mock('../LiveBottleLedger', () => ({ LiveBottleLedger: () => null }))

const customer: Customer = {
  id: '7',
  name: 'Khách A',
  phone: '0900000001',
  type: 'Cá nhân',
  area: '',
  addresses: [],
  legacyOrders: 0,
  initials: 'KA',
  orders: 0,
  bottlesHeld: 0,
  depositHeld: 0,
  debt: 0,
  createdAt: '2026-12-01T03:00:00Z',
  account: { email: 'a@example.test', locked: false },
}

beforeEach(() => {
  mocks.role = 'ADMIN'
  mocks.customer = customer
  mocks.orders = []
  mocks.lock.mockReset().mockResolvedValue(undefined)
  mocks.remove.mockReset().mockResolvedValue(undefined)
  vi.stubGlobal('matchMedia', () => ({
    matches: false,
    addListener() {},
    removeListener() {},
    addEventListener() {},
    removeEventListener() {},
  }))
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    },
  )
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const onClose = vi.fn()
const openMenu = async () => {
  onClose.mockReset()
  render(
    <QueryClientProvider client={new QueryClient()}>
      <MemoryRouter>
        <App>
          <CustomerDrawer customerId="7" onClose={onClose} onEdit={vi.fn()} onCreateOrder={vi.fn()} />
        </App>
      </MemoryRouter>
    </QueryClientProvider>,
  )
  fireEvent.click(screen.getByRole('button', { name: 'Thao tác khác' }))
  await screen.findByText('Lưu trữ hồ sơ')
}

test('chủ cửa hàng khóa tài khoản web sau khi xác nhận', async () => {
  await openMenu()
  expect(screen.getByText('a@example.test')).toBeTruthy()
  fireEvent.click(screen.getByText('Khóa tài khoản web'))
  const accept = await screen.findByRole('button', { name: 'Khóa tài khoản' })
  expect(mocks.lock).not.toHaveBeenCalled()
  fireEvent.click(accept)
  await waitFor(() => expect(mocks.lock).toHaveBeenCalledWith({ id: '7', locked: true }))
})

test('tài khoản đang khóa thì mở khóa được', async () => {
  mocks.customer = { ...customer, account: { email: 'a@example.test', locked: true } }
  await openMenu()
  fireEvent.click(screen.getByText('Mở khóa tài khoản web'))
  fireEvent.click(await screen.findByRole('button', { name: 'Mở khóa' }))
  await waitFor(() => expect(mocks.lock).toHaveBeenCalledWith({ id: '7', locked: false }))
})

test('nhân viên bán hàng và khách chưa có tài khoản không có mục khóa', async () => {
  mocks.role = 'SALES_STAFF'
  await openMenu()
  expect(screen.queryByText('Khóa tài khoản web')).toBeNull()
  cleanup()
  mocks.role = 'ADMIN'
  mocks.customer = { ...customer, account: undefined }
  await openMenu()
  expect(screen.queryByText('Khóa tài khoản web')).toBeNull()
})

test('xóa vĩnh viễn tài khoản chưa phát sinh gì sau khi xác nhận rồi đóng hồ sơ', async () => {
  await openMenu()
  fireEvent.click(screen.getByText('Xóa vĩnh viễn tài khoản'))
  const accept = await screen.findByRole('button', { name: 'Xóa vĩnh viễn' })
  expect(mocks.remove).not.toHaveBeenCalled()
  fireEvent.click(accept)
  await waitFor(() => expect(onClose).toHaveBeenCalled())
  expect(mocks.remove).toHaveBeenCalledWith('7')
})

test('BE từ chối xóa thì báo lý do và giữ hồ sơ đang mở', async () => {
  mocks.remove.mockRejectedValue(new Error('Khách đã có đơn hàng'))
  await openMenu()
  fireEvent.click(screen.getByText('Xóa vĩnh viễn tài khoản'))
  fireEvent.click(await screen.findByRole('button', { name: 'Xóa vĩnh viễn' }))
  await screen.findByText('Khách đã có đơn hàng')
  expect(onClose).not.toHaveBeenCalled()
})

test('không có mục xóa khi khách đã phát sinh, chưa có tài khoản hoặc người xem không phải chủ cửa hàng', async () => {
  const cancelledOrder = { id: '1', status: 'CANCELLED', items: [] }
  const cases = [
    () => (mocks.orders = [cancelledOrder]),
    () => (mocks.customer = { ...customer, orders: 1 }),
    () => (mocks.customer = { ...customer, bottlesHeld: 1 }),
    () => (mocks.customer = { ...customer, depositHeld: 50000 }),
    () => (mocks.customer = { ...customer, account: undefined }),
    () => (mocks.role = 'SALES_STAFF'),
  ]
  for (const change of cases) {
    mocks.role = 'ADMIN'
    mocks.customer = customer
    mocks.orders = []
    change()
    await openMenu()
    expect(screen.queryByText('Xóa vĩnh viễn tài khoản')).toBeNull()
    cleanup()
  }
})
