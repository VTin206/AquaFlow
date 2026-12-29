import { expect, test } from 'vitest'
import type { WaitingOrder } from './components/WaitingOrdersCard'
import { sortWaiting } from './waitingOrders'

const order = (id: string, dueAt: number | undefined, area?: string): WaitingOrder => ({
  id,
  code: id,
  customer: id,
  address: '',
  area,
  dueAt,
  jugs: 1,
  units: 1,
  due: 0,
  redelivery: false,
})

test('hẹn sớm lên trước dù đặt sau, cùng giờ thì gom theo phường', () => {
  const sorted = sortWaiting([
    order('ngày kia', 300),
    order('tối nay B', 200, 'Phường Tân Định'),
    order('không rõ hạn', undefined),
    order('tối nay A', 200, 'Phường Bến Thành'),
    order('tối nay B2', 200, 'Phường Tân Định'),
    order('tối nay chưa rõ phường', 200),
    order('cần giao ngay', 100, 'Phường Tân Định'),
  ])
  expect(sorted.map((item) => item.id)).toEqual([
    'cần giao ngay',
    'tối nay A',
    'tối nay B',
    'tối nay B2',
    'tối nay chưa rõ phường',
    'ngày kia',
    'không rõ hạn',
  ])
})
