import { afterEach, expect, test, vi } from 'vitest'
import { collectionApi, deliveryApi, type DeliveryTrip } from './deliveryApi'
import { deliveryBottleApi } from './deliveryBottleApi'
import { finishStop } from './finishStop'
import { useTripBackend } from './tripBackend'

afterEach(() => vi.restoreAllMocks())

const stop = { id: 5, orderId: 41 }
const input = {
  result: { outcome: 'SUCCESS' as const, recipientName: 'Khách A' },
  bottles: { requestId: 'b', lines: [{ bottleTypeId: 1, quantity: 2 }] },
  collection: { requestId: 'c', amount: 144000, method: 'CASH' as const, bottlesReturned: 0 },
}

test('ghi kết quả trước, rồi vỏ, rồi tiền', async () => {
  const order: string[] = []
  vi.spyOn(deliveryApi, 'assignmentResult').mockImplementation(async () => (order.push('result'), {}) as never)
  vi.spyOn(deliveryBottleApi, 'receive').mockImplementation(async () => (order.push('bottles'), {}) as never)
  vi.spyOn(collectionApi, 'collect').mockImplementation(async () => (order.push('money'), {}) as never)
  await finishStop(7, stop, input)
  expect(order).toEqual(['result', 'bottles', 'money'])
  expect(collectionApi.collect).toHaveBeenCalledWith(7, 41, input.collection)
})

test('ghi được kết quả mà lỗi phần vỏ thì báo rõ và không ghi tiền', async () => {
  vi.spyOn(deliveryApi, 'assignmentResult').mockResolvedValue({} as never)
  vi.spyOn(deliveryBottleApi, 'receive').mockRejectedValue(new Error('Mất kết nối'))
  const collect = vi.spyOn(collectionApi, 'collect')
  await expect(finishStop(7, stop, input)).rejects.toThrow('Đã ghi giao thành công nhưng chưa ghi đủ tiền hoặc vỏ: Mất kết nối')
  expect(collect).not.toHaveBeenCalled()
})

const trip = (...statuses: string[]) =>
  ({ id: 7, orders: statuses.map((orderStatus, id) => ({ id, orderStatus })) }) as unknown as DeliveryTrip

test('xuất kho đủ đơn thì khởi hành luôn', async () => {
  vi.spyOn(deliveryApi, 'dispatch').mockResolvedValue(trip('OUT_FOR_DELIVERY', 'OUT_FOR_DELIVERY'))
  const depart = vi.spyOn(deliveryApi, 'depart').mockResolvedValue(trip())
  await useTripBackend().ops.dispatchAndDepart(trip('PREPARING'))
  expect(depart).toHaveBeenCalledWith(7)
})

test('còn đơn chưa xuất hoặc xuất lỗi thì không khởi hành', async () => {
  const depart = vi.spyOn(deliveryApi, 'depart')
  const dispatch = vi.spyOn(deliveryApi, 'dispatch').mockResolvedValue(trip('OUT_FOR_DELIVERY', 'PREPARING'))
  await expect(useTripBackend().ops.dispatchAndDepart(trip('PREPARING'))).rejects.toThrow('chưa khởi hành')
  dispatch.mockRejectedValue(new Error('Không đủ tồn kho'))
  await expect(useTripBackend().ops.dispatchAndDepart(trip('PREPARING'))).rejects.toThrow('Không đủ tồn kho')
  expect(depart).not.toHaveBeenCalled()
})
