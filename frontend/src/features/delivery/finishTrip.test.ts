import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { collectionApi, deliveryApi, type DeliveryTrip, type TripCollections } from './deliveryApi'
import { deliveryBottleApi } from './deliveryBottleApi'
import { finishTrip, FinishTripError, handoverTotals, type FinishTripInput } from './finishTrip'

/** BE giả: giữ kết quả và phiếu thu như thật để kiểm tra bấm lại không ghi trùng. */
let trip: DeliveryTrip
let collections: TripCollections
const settle = vi.spyOn(deliveryApi, 'settle')
const result = vi.spyOn(deliveryApi, 'assignmentResult')
const collect = vi.spyOn(collectionApi, 'collect')
const receive = vi.spyOn(deliveryBottleApi, 'receive')

beforeEach(() => {
  trip = {
    id: 7,
    status: 'IN_PROGRESS',
    orders: [
      { id: 1, orderId: 41, latestAttempt: null },
      { id: 2, orderId: 42, latestAttempt: null },
    ],
  } as unknown as DeliveryTrip
  collections = { receipts: [], balances: [], cashExpected: 0, bottlesExpected: 0, depositExpected: 0 }
  vi.spyOn(deliveryApi, 'detail').mockImplementation(async () => structuredClone(trip))
  vi.spyOn(collectionApi, 'get').mockImplementation(async () => structuredClone(collections))
  result.mockImplementation(async (id, input) => {
    trip.orders.find((stop) => stop.id === id)!.latestAttempt = { outcome: input.outcome } as never
    return {} as never
  })
  receive.mockImplementation(async (id, input) => {
    // BE ghi vỏ bằng một phiếu thu 0 đồng của đơn.
    collections.receipts.push({ id: collections.receipts.length + 1, orderId: id + 40, amount: 0, depositAmount: 0 } as never)
    collections.bottlesExpected += input.lines.reduce((sum, line) => sum + line.quantity, 0)
    return {} as never
  })
  collect.mockImplementation(async (_, orderId, input) => {
    collections.receipts.push({ id: collections.receipts.length + 1, orderId, amount: input.amount } as never)
    if (input.method === 'CASH') collections.cashExpected += input.amount
    return structuredClone(collections)
  })
  settle.mockResolvedValue(trip)
})
afterEach(() => vi.clearAllMocks())

const money = (requestId: string, amount: number, method: 'CASH' | 'BANK_TRANSFER' = 'CASH') => ({
  requestId,
  amount,
  method,
  bottlesReturned: 0,
  depositAmount: 0,
})
const success = { outcome: 'SUCCESS' as const, recipientName: 'Khách A' }
const stops: FinishTripInput['stops'] = [
  {
    stop: { id: 1, orderId: 41, orderCode: 'AQ-41' },
    input: {
      result: success,
      bottles: { requestId: 'b1', lines: [{ bottleTypeId: 1, quantity: 2 }] },
      collection: money('m1', 144000),
    },
  },
  { stop: { id: 2, orderId: 42, orderCode: 'AQ-42' }, input: { result: success, collection: money('m2', 72000, 'BANK_TRANSFER') } },
]
const totals = { cash: 144000, bottles: 2, deposit: 0 }
const input = (change: Partial<FinishTripInput> = {}): FinishTripInput => ({
  stops,
  expected: totals,
  received: totals,
  knownReceipts: [],
  progress: {},
  ...change,
})
const failure = async (value: FinishTripInput) => {
  const error = await finishTrip(7, value).catch((caught: unknown) => caught)
  expect(error).toBeInstanceOf(FinishTripError)
  return error as FinishTripError
}

test('chuyển khoản không tính vào tiền phải nộp, phần đã ghi không cộng hai lần', () => {
  expect(handoverTotals(collections, stops, {})).toEqual(totals)
  const recorded = { ...collections, cashExpected: 144000, bottlesExpected: 2 }
  expect(handoverTotals(recorded, stops, { 1: ['result', 'bottles', 'collection'] })).toEqual(totals)
})

test('ghi mọi đơn rồi mới đối soát, giữ số đếm thật và lý do lệch', async () => {
  await finishTrip(7, input({ received: { ...totals, cash: 140000 }, note: 'Thiếu 4.000' }))
  expect(result).toHaveBeenCalledTimes(2)
  expect(settle).toHaveBeenCalledWith(7, {
    cashReported: 144000,
    cashConfirmed: 140000,
    bottlesExpected: 2,
    bottlesConfirmed: 2,
    depositReported: 0,
    depositConfirmed: 0,
    note: 'Thiếu 4.000',
  })
})

test('một đơn lỗi thì các đơn khác vẫn ghi, chưa đối soát; bấm lại chỉ ghi phần thiếu', async () => {
  collect.mockRejectedValueOnce(new Error('Mất kết nối'))
  const error = await failure(input())
  expect(Object.keys(error.failed)).toEqual(['1'])
  expect(error.progress).toEqual({ 1: ['result', 'bottles'], 2: ['result', 'collection'] })
  expect(settle).not.toHaveBeenCalled()

  await finishTrip(7, input({ progress: error.progress }))
  expect(result).toHaveBeenCalledTimes(2)
  expect(receive).toHaveBeenCalledTimes(1)
  expect(collect.mock.calls.map((call) => call[2].requestId)).toEqual(['m1', 'm2', 'm1'])
  expect(settle).toHaveBeenCalledTimes(1)
})

test('BE đã lưu mà mất phản hồi: bấm lại không ghi kết quả hay tiền lần hai, kể cả khi đã sửa số', async () => {
  const save = collect.getMockImplementation()!
  collect.mockImplementationOnce(async (...args) => {
    await save(...args)
    throw new Error('Mất kết nối')
  })
  const error = await failure(input())
  const edited = [{ ...stops[0], input: { ...stops[0].input, collection: money('m1-sua', 100000) } }, stops[1]]
  await finishTrip(7, input({ stops: edited, progress: error.progress }))
  expect(collections.receipts.filter((receipt) => receipt.orderId === 41 && receipt.amount > 0)).toHaveLength(1)
  expect(collections.cashExpected).toBe(144000)
})

test('đơn đã được người khác ghi khác kết quả thì báo ở đơn đó', async () => {
  trip.orders[0].latestAttempt = { outcome: 'FAILED' } as never
  const error = await failure(input())
  expect(error.failed[1]).toContain('đã được ghi là giao thất bại')
  expect(settle).not.toHaveBeenCalled()
})

test('số phải nộp trên BE khác màn hình thì không đối soát', async () => {
  const error = await failure(input({ expected: { ...totals, cash: 1 } }))
  expect(error.message).toContain('Số phải nộp vừa thay đổi')
  expect(settle).not.toHaveBeenCalled()
})

test('chuyến đã đối soát thì không ghi gì thêm', async () => {
  trip.status = 'COMPLETED'
  await finishTrip(7, input())
  expect(result).not.toHaveBeenCalled()
  expect(settle).not.toHaveBeenCalled()
})
