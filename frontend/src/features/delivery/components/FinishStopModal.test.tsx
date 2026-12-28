// @vitest-environment jsdom
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { DeliveryStop, TripCollections } from '../deliveryApi'
import { deliveryBottleApi, type DeliveryBottles } from '../deliveryBottleApi'
import type { FinishStopInput } from '../finishStop'
import { FinishStopModal } from './FinishStopModal'

vi.mock('@/features/auth/useAuth', () => ({ useAuth: () => ({ user: { email: 'staff@test.local' } }) }))

const stop = {
  id: 5,
  orderId: 41,
  orderCode: 'AQ-41',
  orderStatus: 'OUT_FOR_DELIVERY',
  recipientName: 'Khách A',
  latestAttempt: null,
  items: [],
} as unknown as DeliveryStop
const delivered = { ...stop, orderStatus: 'DELIVERED', latestAttempt: { id: 1, outcome: 'SUCCESS' } } as unknown as DeliveryStop
const bottles: DeliveryBottles = {
  tracked: true,
  linkedCustomer: true,
  given: false,
  canReturn: false,
  lines: [{ bottleTypeId: 1, name: 'Bình 19 lít', given: 2, returned: 0, unitDeposit: 60000 }],
  receipts: [],
}
const money = (due: number, receipts: TripCollections['receipts'] = []): TripCollections => ({
  receipts,
  balances: [{ orderId: 41, total: 144000, paid: 144000 - due, due, bottlesToExchange: 2 }],
  cashExpected: 0,
  bottlesExpected: 0,
  depositExpected: 0,
})

beforeEach(() => {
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
})
afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

function show(props: { stop?: DeliveryStop; collections?: TripCollections; bottles?: DeliveryBottles } = {}) {
  vi.spyOn(deliveryBottleApi, 'get').mockResolvedValue(props.bottles ?? bottles)
  const onSubmit = vi.fn<(input: FinishStopInput) => Promise<void>>(async () => {})
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <FinishStopModal
        stop={props.stop ?? stop}
        collections={props.collections ?? money(144000)}
        loading={false}
        onClose={vi.fn()}
        onSubmit={onSubmit}
      />
    </QueryClientProvider>,
  )
  return onSubmit
}
const type = async (label: string, value: string) => fireEvent.change(await screen.findByLabelText(label), { target: { value } })
const save = () => fireEvent.click(screen.getByRole('button', { name: 'Lưu' }))

test('giao xong: chỉ nhập số vỏ, kết quả và tiền đã điền sẵn', async () => {
  const onSubmit = show()
  await type('Bình 19 lít thực thu', '2')
  expect(screen.queryByText('Cọc vỏ thiếu')).toBeNull()
  save()
  await waitFor(() => expect(onSubmit).toHaveBeenCalledTimes(1))
  const input = onSubmit.mock.calls[0]![0]
  expect(input.result).toMatchObject({ outcome: 'SUCCESS', recipientName: 'Khách A' })
  expect(input.bottles?.lines).toEqual([{ bottleTypeId: 1, quantity: 2 }])
  expect(input.collection).toMatchObject({ amount: 144000, depositAmount: 0, method: 'CASH', bottlesReturned: 0 })
})

test('quên nhập vỏ thì không lưu', async () => {
  const onSubmit = show()
  await screen.findByLabelText('Bình 19 lít thực thu')
  save()
  expect(await screen.findByText('Nhập số vỏ, không có thì ghi 0.')).toBeTruthy()
  expect(onSubmit).not.toHaveBeenCalled()
})

test('khách trả thiếu vỏ thì điền sẵn tiền cọc của phần thiếu', async () => {
  const onSubmit = show()
  await type('Bình 19 lít thực thu', '1')
  await waitFor(() => expect((screen.getByLabelText('Cọc vỏ thực thu') as HTMLInputElement).value).toBe('60.000'))
  fireEvent.click(screen.getByText('Chuyển khoản'))
  save()
  await waitFor(() => expect(onSubmit).toHaveBeenCalledTimes(1))
  expect(onSubmit.mock.calls[0]![0].collection).toMatchObject({ amount: 144000, depositAmount: 60000, method: 'BANK_TRANSFER' })
})

test('đơn đã trả trước, không có vỏ thì chỉ ghi kết quả', async () => {
  const onSubmit = show({ collections: money(0), bottles: { ...bottles, lines: [] } })
  await waitFor(() => expect((screen.getByRole('button', { name: 'Lưu' }) as HTMLButtonElement).disabled).toBe(false))
  expect(screen.queryByText('Phải thu')).toBeNull()
  save()
  await waitFor(() => expect(onSubmit).toHaveBeenCalledTimes(1))
  expect(onSubmit.mock.calls[0]![0]).toMatchObject({ bottles: undefined, collection: undefined })
})

test('giao thất bại: bắt chọn lý do, không gửi tiền hay vỏ', async () => {
  const onSubmit = show()
  fireEvent.click(screen.getByText('Giao thất bại'))
  await screen.findByLabelText('Lý do thất bại')
  save()
  expect(await screen.findByText('Chọn hoặc nhập lý do giao thất bại.')).toBeTruthy()
  await type('Lý do thất bại', 'Khách vắng nhà')
  save()
  await waitFor(() =>
    expect(onSubmit).toHaveBeenCalledWith({ result: { outcome: 'FAILED', failureReason: 'Khách vắng nhà', note: undefined } }),
  )
})

test('điểm đã giao: chỉ còn phần chưa thu, trừ cọc đã thu, gửi lại giữ nguyên mã yêu cầu', async () => {
  const receipt = {
    id: 1,
    orderId: 41,
    amount: 0,
    method: 'CASH',
    bottlesReturned: 0,
    recordedBy: 1,
    createdAt: '',
    depositAmount: 60000,
  } as const
  const onSubmit = show({ stop: delivered, collections: money(44000, [receipt]), bottles: { ...bottles, given: true, canReturn: true } })
  await waitFor(() => expect((screen.getByLabelText('Cọc vỏ thực thu') as HTMLInputElement).value).toBe('60.000'))
  expect(screen.queryByText('Kết quả')).toBeNull()
  save()
  await waitFor(() => expect(onSubmit).toHaveBeenCalledTimes(1))
  save()
  await waitFor(() => expect(onSubmit).toHaveBeenCalledTimes(2))
  const [first, second] = onSubmit.mock.calls.map(([input]) => input)
  expect(first).toMatchObject({ result: undefined, bottles: undefined, collection: { amount: 44000, depositAmount: 60000 } })
  expect(second!.collection!.requestId).toBe(first!.collection!.requestId)
})
