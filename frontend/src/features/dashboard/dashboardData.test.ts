import { expect, test } from 'vitest'
import { deliveryToday, orderTasks } from './dashboardData'
import type { Order } from '@/features/orders/types'

const now = new Date(2026, 10, 12, 10, 0)
const at = (day: number, hour: number) => new Date(2026, 10, day, hour, 0).toISOString()
const order = (id: string, patch: Partial<Order>): Order =>
  ({
    id,
    customer: id,
    phone: '',
    address: '',
    items: '',
    total: 0,
    time: '',
    status: 'Đã xác nhận',
    method: 'Giao tận nơi',
    channel: 'Điện thoại',
    lines: [],
    deliveryFee: 0,
    payments: [],
    history: [],
    stockReserved: false,
    ...patch,
  }) as Order

test('còn phải giao gồm đơn hẹn hôm nay, hẹn ngày trước còn sót và đơn đang trên đường; xếp theo giờ hẹn', () => {
  const result = deliveryToday(
    [
      order('chieu', { appointment: at(12, 15) }),
      order('sot-hom-qua', { appointment: at(11, 9), status: 'Đang chuẩn bị' }),
      order('dang-giao-khong-hen', { status: 'Đang giao' }),
      order('ngay-mai', { appointment: at(13, 9) }),
      order('tai-quay', { appointment: at(12, 9), method: 'Tại quầy' }),
      order('da-huy', { appointment: at(12, 9), status: 'Đã hủy' }),
      order('that-bai', { appointment: at(12, 8), status: 'Giao thất bại' }),
    ],
    now,
  )
  expect(result.remaining.map((item) => item.id)).toEqual(['sot-hom-qua', 'chieu', 'dang-giao-khong-hen'])
  expect(result.late).toBe(1)
})

test('đơn đã xác nhận không hẹn giờ phải giao sớm nhất nên có trong danh sách giao hôm nay, xếp theo lúc đặt', () => {
  const placed = (day: number, hour: number) => [{ at: at(day, hour), message: 'Tạo đơn' }]
  const result = deliveryToday(
    [
      order('hen-chieu', { appointment: at(12, 15), history: placed(11, 8) }),
      order('khong-hen', { history: placed(12, 9) }),
      order('khong-hen-cho-xac-nhan', { status: 'Chờ xác nhận', history: placed(12, 9) }),
      order('khong-hen-hom-qua', { history: placed(11, 9) }),
      order('that-bai', { status: 'Đang giao', lastAttemptFailed: true, history: placed(11, 9) }),
    ],
    now,
  )
  expect(result.remaining.map((item) => item.id)).toEqual(['khong-hen-hom-qua', 'khong-hen', 'hen-chieu'])
  expect(result.late).toBe(0)
})

test('việc cần làm nhận đơn giao thất bại theo cờ của BE và để đơn chờ lâu lên trước', () => {
  const placed = (hour: number) => [{ at: at(12, hour), message: 'Tạo đơn' }]
  const debt = { paid: 0, due: 50_000, refundDue: 0 }
  const result = orderTasks(
    [
      order('moi-dat', { status: 'Chờ xác nhận', history: placed(9) }),
      order('cho-lau', { status: 'Chờ xác nhận', history: placed(7) }),
      order('that-bai', { status: 'Đang giao', lastAttemptFailed: true, history: placed(8) }),
      order('dang-giao', { status: 'Đang giao', history: placed(8) }),
      order('con-no', { status: 'Đã giao', paymentBalance: debt }),
      order('da-thu-du', { status: 'Đã giao', paymentBalance: { ...debt, due: 0 } }),
    ],
    now.getTime(),
  )
  const ids = (list: Order[]) => list.map((item) => item.id)
  expect(ids(result.failed)).toEqual(['that-bai'])
  expect(ids(result.pending)).toEqual(['cho-lau', 'moi-dat'])
  expect(ids(result.unpaid)).toEqual(['con-no'])
})

test('đã giao hôm nay dùng giờ giao, thiếu giờ giao thì dùng ngày hẹn', () => {
  const result = deliveryToday(
    [
      order('giao-sang', { status: 'Đã giao', deliveredAt: at(12, 8), appointment: at(11, 17) }),
      order('hoan-tat-theo-hen', { status: 'Đã hoàn tất', appointment: at(12, 7) }),
      order('giao-hom-qua', { status: 'Đã giao', deliveredAt: at(11, 16), appointment: at(12, 9) }),
    ],
    now,
  )
  expect(result.delivered).toBe(2)
  expect(result.remaining).toEqual([])
})
