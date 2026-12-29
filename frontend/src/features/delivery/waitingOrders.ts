import dayjs from 'dayjs'
import { createdAtOf, jugCount, knownAmountDue, orderedAtOf, type Order } from '@/features/orders/types'
import type { WaitingOrder } from './components/WaitingOrdersCard'
import type { AvailableOrder } from './deliveryApi'

/** Hạn để xếp thứ tự: giờ hẹn; không hẹn thì cần giao ngay trong ngày đặt. */
function dueAtOf(order: Order) {
  if (order.appointment) return Date.parse(order.appointment)
  const created = createdAtOf(order)
  return created ? dayjs(created).startOf('day').valueOf() : undefined
}

/** Cần giao sớm nhất lên trước; cùng khung giờ thì cùng phường nằm cạnh nhau, rồi tới đơn đặt trước. */
export function sortWaiting(orders: WaitingOrder[]) {
  const due = (order: WaitingOrder) => order.dueAt ?? Infinity
  return orders
    .map((order, index) => ({ order, index }))
    .sort(
      (a, b) =>
        (due(a.order) === due(b.order) ? 0 : due(a.order) - due(b.order)) ||
        Number(!a.order.area) - Number(!b.order.area) ||
        (a.order.area ?? '').localeCompare(b.order.area ?? '', 'vi') ||
        a.index - b.index,
    )
    .map(({ order }) => order)
}

/** Đơn chờ xếp chuyến từ BE, bổ sung số bình, tiền cần thu và giờ hẹn từ danh sách đơn (nếu có). */
export const toWaitingOrder = (item: AvailableOrder, order?: Order): WaitingOrder => ({
  id: String(item.id),
  code: item.orderCode,
  customer: item.recipientName || order?.customer || 'Khách hàng',
  address: item.deliveryAddress ?? '',
  area: order?.area?.trim() || undefined,
  appointment: order?.appointment,
  appointmentUntil: order?.appointmentUntil,
  jugs: order ? jugCount(order) : 0,
  units: order ? order.lines.reduce((sum, line) => sum + line.quantity, 0) : 0,
  due: order ? knownAmountDue(order) : null,
  dueAt: order && dueAtOf(order),
  redelivery: item.redeliveryEligible,
  orderedAt: order ? orderedAtOf(order) : undefined,
})
