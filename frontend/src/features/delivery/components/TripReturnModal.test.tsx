// @vitest-environment jsdom
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { cleanup, configure, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { DeliveryTrip, TripCollections } from '../deliveryApi'
import { deliveryBottleApi } from '../deliveryBottleApi'
import { FinishTripError, type FinishTripInput } from '../finishTrip'
import { TripReturnModal } from './TripReturnModal'

vi.mock('@/features/auth/useAuth', () => ({ useAuth: () => ({ user: { email: 'staff@test.local' } }) }))

// Cửa sổ nhiều ô nhập nên jsdom kiểm tra form lâu hơn mức chờ mặc định.
configure({ asyncUtilTimeout: 4000 })
vi.setConfig({ testTimeout: 20000 })

const stop = (id: number, change = {}) => ({
  id,
  orderId: 40 + id,
  orderCode: `AQ-${40 + id}`,
  orderStatus: 'OUT_FOR_DELIVERY',
  recipientName: `Khách ${id}`,
  latestAttempt: null,
  items: [],
  ...change,
})
const trip = {
  id: 7,
  status: 'IN_PROGRESS',
  orders: [stop(1), stop(2), stop(3, { orderStatus: 'DELIVERED', latestAttempt: { id: 9, outcome: 'SUCCESS' } })],
} as unknown as DeliveryTrip
const collections: TripCollections = {
  receipts: [{ id: 90, orderId: 43, amount: 50000, method: 'CASH', bottlesReturned: 0, recordedBy: 1, createdAt: '', depositAmount: 0 }],
  balances: [
    { orderId: 41, total: 144000, paid: 0, due: 144000, bottlesToExchange: 2 },
    { orderId: 42, total: 72000, paid: 72000, due: 0, bottlesToExchange: 2 },
    { orderId: 43, total: 50000, paid: 50000, due: 0, bottlesToExchange: 0 },
  ],
  cashExpected: 50000,
  bottlesExpected: 0,
  depositExpected: 0,
}

beforeEach(() => {
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    },
  )
  Element.prototype.scrollIntoView = vi.fn()
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: vi.fn(() => ({ matches: false, addListener() {}, removeListener() {}, addEventListener() {}, removeEventListener() {} })),
  })
})
afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

async function show(onSubmit = vi.fn<(input: FinishTripInput) => Promise<void>>(async () => {}), linkedCustomer = true) {
  vi.spyOn(deliveryBottleApi, 'get').mockImplementation(async (id) => ({
    tracked: id !== 3,
    linkedCustomer,
    given: false,
    canReturn: false,
    lines: id === 3 ? [] : [{ bottleTypeId: 1, name: 'Bình 19 lít', given: 2, returned: 0, unitDeposit: 60000 }],
    receipts: [],
  }))
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <TripReturnModal trip={trip} collections={collections} loading={false} onClose={vi.fn()} onSubmit={onSubmit} />
    </QueryClientProvider>,
  )
  await screen.findByLabelText('Tiền mặt thực nhận')
  return onSubmit
}
const type = (label: string, value: string) => fireEvent.change(screen.getByLabelText(label), { target: { value } })
const finish = () => fireEvent.click(screen.getByRole('button', { name: 'Hoàn tất chuyến' }))

test('điền sẵn đơn bình thường, chỉ cần đếm tiền và vỏ', async () => {
  const onSubmit = await show()
  finish()
  await waitFor(() => expect(screen.getByLabelText('Tiền mặt thực nhận').getAttribute('aria-invalid')).toBe('true'))
  expect(onSubmit).not.toHaveBeenCalled()

  type('Tiền mặt thực nhận', '194000')
  type('Vỏ bình thực nhận', '4')
  await screen.findByLabelText('Ghi chú')
  finish()
  await waitFor(() => expect(onSubmit).toHaveBeenCalled())
  const input = onSubmit.mock.calls[0][0]
  expect(input.expected).toEqual({ cash: 194000, bottles: 4, deposit: 0 })
  expect(input.received).toEqual(input.expected)
  expect(input.knownReceipts).toEqual([90])
  // Đơn 3 đã ghi từ trước nên không gửi lại; đơn 2 trả trước nên chỉ có vỏ.
  expect(input.stops.map((item) => item.stop.id)).toEqual([1, 2])
  expect(input.stops[0].input).toMatchObject({
    result: { outcome: 'SUCCESS', recipientName: 'Khách 1' },
    bottles: { lines: [{ bottleTypeId: 1, quantity: 2 }] },
    collection: { amount: 144000, depositAmount: 0, method: 'CASH' },
  })
  expect(input.stops[1].input.collection).toBeUndefined()
})

test('thiếu vỏ thì tính cọc, đơn thất bại phải có lý do và không tính tiền', async () => {
  const onSubmit = await show()
  type('AQ-42: Bình 19 lít', '1')
  expect(((await screen.findByLabelText('AQ-42: cọc vỏ')) as HTMLInputElement).value).toBe('60.000')
  fireEvent.click(screen.getAllByText('Thất bại')[0])
  type('Tiền mặt thực nhận', '50000')
  type('Vỏ bình thực nhận', '1')
  type('Cọc vỏ thực nhận', '60000')
  await screen.findByLabelText('AQ-41: lý do thất bại')
  finish()
  await screen.findByText('Chọn hoặc nhập lý do.')
  expect(onSubmit).not.toHaveBeenCalled()

  fireEvent.change(screen.getByLabelText('AQ-41: lý do thất bại'), { target: { value: 'Khách vắng nhà' } })
  finish()
  await waitFor(() => expect(onSubmit).toHaveBeenCalled())
  const input = onSubmit.mock.calls[0][0]
  expect(input.expected).toEqual({ cash: 50000, bottles: 1, deposit: 60000 })
  expect(input.stops[0].input).toEqual({ result: { outcome: 'FAILED', failureReason: 'Khách vắng nhà', note: undefined } })
})

test('khách lẻ không có sổ vỏ: không nhập theo đơn nhưng vẫn đếm vỏ mang về', async () => {
  const onSubmit = await show(undefined, false)
  expect(screen.queryByLabelText('AQ-41: Bình 19 lít')).toBeNull()
  type('Tiền mặt thực nhận', '194000')
  type('Vỏ bình thực nhận', '3')
  fireEvent.change(await screen.findByLabelText('Lý do chênh lệch'), { target: { value: 'Khách lẻ trả vỏ' } })
  finish()
  await waitFor(() => expect(onSubmit).toHaveBeenCalled())
  expect(onSubmit.mock.calls[0][0]).toMatchObject({ expected: { bottles: 0 }, received: { bottles: 3 }, note: 'Khách lẻ trả vỏ' })
})

test('đếm lệch thì bắt ghi lý do', async () => {
  const onSubmit = await show()
  type('Tiền mặt thực nhận', '190000')
  type('Vỏ bình thực nhận', '4')
  expect(await screen.findByText('Thiếu 4.000 ₫')).toBeTruthy()
  finish()
  await screen.findByText('Ghi lý do thiếu hoặc thừa.')
  expect(onSubmit).not.toHaveBeenCalled()
})

test('lỗi giữa chừng: báo ở đúng đơn, khóa phần đã ghi, bấm lại dùng cùng mã yêu cầu', async () => {
  const onSubmit = await show(
    vi
      .fn<(input: FinishTripInput) => Promise<void>>()
      .mockRejectedValueOnce(new FinishTripError('Còn 1 đơn', { 1: ['result'], 2: ['result', 'bottles'] }, { 1: 'Mất kết nối' }))
      .mockResolvedValue(undefined),
  )
  type('Tiền mặt thực nhận', '194000')
  type('Vỏ bình thực nhận', '4')
  await screen.findByLabelText('Ghi chú')
  finish()
  expect((await screen.findByRole('alert')).textContent).toBe('Mất kết nối')
  expect((screen.getByLabelText('AQ-42: Bình 19 lít') as HTMLInputElement).disabled).toBe(true)
  expect((screen.getByLabelText('AQ-41: Bình 19 lít') as HTMLInputElement).disabled).toBe(false)
  // Màn hình thật nhận số mới từ BE; ở đây số BE đứng yên nên đơn 2 không còn được cộng vào vỏ phải nộp.
  type('Vỏ bình thực nhận', '2')
  await screen.findByLabelText('Ghi chú')
  finish()
  await waitFor(() => expect(onSubmit).toHaveBeenCalledTimes(2))
  const [first, second] = onSubmit.mock.calls.map((call) => call[0])
  expect(second.progress).toEqual({ 1: ['result'], 2: ['result', 'bottles'] })
  expect(second.stops[0].input.collection?.requestId).toBe(first.stops[0].input.collection?.requestId)
})
