// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { App } from 'antd'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import type { DeliveryDriver } from '../deliveryApi'
import { CreateTripModal } from './CreateTripModal'
import type { WaitingOrder } from './WaitingOrdersCard'

const mocks = vi.hoisted(() => ({ drivers: [] as unknown[], create: vi.fn() }))
vi.mock('@/features/auth/useAuth', () => ({ useAuth: () => ({ user: { id: 1, name: 'Chủ', role: 'Chủ cửa hàng' } }) }))
vi.mock('../tripBackend', () => ({
  useTripBackend: () => ({
    useVehicles: () => ({ data: [], isPending: false }),
    useDrivers: () => ({ data: mocks.drivers, isPending: false, isError: false, error: null, refetch: vi.fn() }),
    ops: { create: mocks.create, refresh: vi.fn() },
  }),
}))

beforeEach(() => {
  mocks.create.mockReset().mockResolvedValue({ tripId: 5, failed: [] })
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

const order = { id: '3', code: 'DH-3', customer: 'Khách A', address: '1 Lê Lợi', units: 2, due: 0 } as WaitingOrder
const show = (drivers: DeliveryDriver[]) => {
  mocks.drivers = drivers
  const onCreated = vi.fn()
  render(
    <QueryClientProvider client={new QueryClient()}>
      <App>
        <CreateTripModal orders={[order]} onClose={vi.fn()} onCreated={onCreated} />
      </App>
    </QueryClientProvider>,
  )
  return onCreated
}
const submit = () => screen.getByRole<HTMLButtonElement>('button', { name: 'Tạo chuyến' })

test('người đang thao tác rảnh thì được chọn sẵn, tạo chuyến ngay', async () => {
  const onCreated = show([
    { id: 1, name: 'Chủ', busyTripId: null },
    { id: 2, name: 'Bình', busyTripId: null },
  ])
  fireEvent.click(submit())
  await waitFor(() => expect(onCreated).toHaveBeenCalledWith(5, []))
  expect(mocks.create.mock.calls[0][0]).toMatchObject({ driverId: 1 })
})

test('người đang thao tác bận thì không chọn sẵn, phải chọn người rảnh', async () => {
  const onCreated = show([
    { id: 1, name: 'Chủ', busyTripId: 1 },
    { id: 2, name: 'Bình', busyTripId: null },
  ])
  fireEvent.click(submit())
  await screen.findByText('Chọn nhân viên phụ trách.')
  expect(mocks.create).not.toHaveBeenCalled()

  fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Nhân viên phụ trách' }))
  const busy = await screen.findByText('Chủ · đang ở chuyến #1')
  expect(busy.closest('.ant-select-item-option-disabled')).toBeTruthy()
  fireEvent.click(busy)
  fireEvent.click(screen.getByText('Bình'))
  fireEvent.click(submit())
  await waitFor(() => expect(onCreated).toHaveBeenCalled())
  expect(mocks.create.mock.calls[0][0]).toMatchObject({ driverId: 2 })
})

test('mọi người đều bận thì báo ngay và khóa nút tạo', () => {
  show([
    { id: 1, name: 'Chủ', busyTripId: 1 },
    { id: 2, name: 'Bình', busyTripId: 4 },
  ])
  expect(screen.getByText(/Mọi nhân viên đều đang có chuyến/)).toBeTruthy()
  expect(submit().disabled).toBe(true)
})
