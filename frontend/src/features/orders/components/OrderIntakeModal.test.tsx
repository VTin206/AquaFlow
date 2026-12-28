// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App } from 'antd'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import type { RoleCode } from '@/features/auth/permissions'
import { previewManualOrder } from '../manualOrderIntake'
import { OrderIntakeModal } from './OrderIntakeModal'

const mocks = vi.hoisted(() => ({ role: 'ADMIN' as string }))
vi.mock('@/features/auth/useStaff', () => ({ useStaff: () => ({ name: 'Nhân viên', role: mocks.role as RoleCode, roleName: '' }) }))
vi.mock('@/features/customers/useCustomers', () => ({ useCustomer: () => ({}), useCustomerSearch: () => ({}) }))
vi.mock('../orderData', () => ({ useOrderList: () => ({ data: [] }) }))
vi.mock('../useOrderIntake', () => ({
  useIntakeProducts: () => ({ products: [], isPending: false, error: null, refetch: vi.fn() }),
  useIntakeAddresses: () => ({ addresses: [], isError: false, refetch: vi.fn() }),
  useIntakeDeliveryFee: () => ({ fee: 0, isError: false }),
  useSaveOrderEdit: () => ({ mutate: vi.fn(), isPending: false }),
  useSubmitIntake: () => ({ mutate: vi.fn(), isPending: false }),
}))
vi.mock('../manualOrderIntake', async (load) => ({
  ...(await load<typeof import('../manualOrderIntake')>()),
  previewManualOrder: vi.fn(() => new Promise(() => {})),
}))

beforeEach(() => {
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
  vi.clearAllMocks()
})

test.each(['ADMIN', 'SALES_STAFF'])('%s dán được tin nhắn của khách để phân tích', async (role) => {
  mocks.role = role
  render(
    <QueryClientProvider client={new QueryClient()}>
      <App>
        <OrderIntakeModal onClose={() => {}} />
      </App>
    </QueryClientProvider>,
  )
  fireEvent.click(await screen.findByRole('button', { name: 'Dán tin nhắn' }))
  fireEvent.change(screen.getByLabelText('Tin nhắn đặt hàng'), { target: { value: '2 thùng Aquafina' } })
  fireEvent.click(screen.getByRole('button', { name: 'Phân tích và điền form' }))
  await waitFor(() => expect(vi.mocked(previewManualOrder).mock.calls[0]?.[0]).toBe('2 thùng Aquafina'))
})
