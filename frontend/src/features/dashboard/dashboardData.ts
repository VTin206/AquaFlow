import { deliveryDeadline } from '@/shared/utils/deliveryWindow'
import { orderFilterStatus } from '@/features/orders/orderData'
import { amountDue, compareOrderPriority, createdAtOf, type Order, type OrderStatus } from '@/features/orders/types'
import { localDay } from '@/features/reports/reportService'

const OPEN: OrderStatus[] = ['Chờ xác nhận', 'Đã xác nhận', 'Đang chuẩn bị', 'Đang giao']
const DONE: OrderStatus[] = ['Đã giao', 'Đã hoàn tất']
/** Không hẹn giờ thì cần giao ngay từ lúc đặt. */
const dueAt = (order: Order) => order.appointment ?? createdAtOf(order) ?? '9'

/**
 * Đơn cần xử lý. Giao thất bại nhận theo cờ của BE (đơn vẫn giữ trạng thái cũ);
 * đơn thất bại và chờ xác nhận xếp như trang Đơn hàng: việc cần làm sớm nhất lên trước.
 */
export function orderTasks(orders: Order[], now = Date.now()) {
  const urgentFirst = (status: OrderStatus) =>
    orders.filter((order) => orderFilterStatus(order) === status).sort((a, b) => compareOrderPriority(a, b, now))
  return {
    failed: urgentFirst('Giao thất bại'),
    pending: urgentFirst('Chờ xác nhận'),
    /** Đã giao mà chưa thu đủ. */
    unpaid: orders.filter((order) => DONE.includes(order.status) && amountDue(order) > 0),
  }
}

/**
 * Tiến độ giao trong ngày.
 * - Còn phải giao: đơn giao tận nơi chưa xong, hẹn tới hết hôm nay (kể cả hẹn ngày trước còn sót), đã xác nhận mà
 *   không hẹn giờ (giao sớm nhất) hoặc đang trên đường. Đơn giao thất bại nằm ở việc cần làm.
 * - Đã giao: đơn giao xong hôm nay. Danh sách đơn của BE chưa có giờ giao nên tạm tính theo ngày hẹn.
 * - Trễ: đơn còn phải giao đã quá giờ hẹn.
 */
export function deliveryToday(orders: Order[], now = new Date()) {
  const today = localDay(now.toISOString())
  const delivery = orders.filter((order) => order.method === 'Giao tận nơi')
  const remaining = delivery
    .filter(
      (order) =>
        OPEN.includes(orderFilterStatus(order)) &&
        (order.status === 'Đang giao' ||
          (order.appointment === undefined ? order.status !== 'Chờ xác nhận' : localDay(order.appointment) <= today)),
    )
    .sort((a, b) => dueAt(a).localeCompare(dueAt(b)))
  const delivered = delivery.filter((order) => {
    if (!DONE.includes(order.status)) return false
    const at = order.deliveredAt ?? order.appointment
    return at !== undefined && localDay(at) === today
  })
  // Đơn hẹn theo khung giờ chỉ trễ khi đã qua cuối khung.
  const isLate = (order: Order) => {
    const deadline = deliveryDeadline(order.appointment, order.appointmentUntil)
    return deadline !== undefined && Date.parse(deadline) < now.getTime()
  }
  return { remaining, delivered: delivered.length, late: remaining.filter(isLate).length, isLate }
}
