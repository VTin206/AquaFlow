import { relativeDateTime } from '@/shared/utils/format'
import { deliveryDeadline, formatDeliveryWindow, withWindowEnd } from '@/shared/utils/deliveryWindow'
export type OrderStatus =
  'Chờ xác nhận' | 'Đã xác nhận' | 'Đang chuẩn bị' | 'Đang giao' | 'Đã giao' | 'Giao thất bại' | 'Đã hoàn tất' | 'Đã hủy'

export type OrderLine = { productId: string; name: string; unit: string; quantity: number; unitPrice: number }
export type Payment = {
  id: string
  /** Luôn dương; phiếu hoàn tiền có `refund` và được trừ khi tính số đã thu. */
  amount: number
  method: 'Tiền mặt' | 'Chuyển khoản'
  reference?: string
  recordedAt: string
  refund?: boolean
  /** Nhân viên ghi phiếu. */
  by?: string
}
export type OrderEvent = { at: string; message: string; by?: string }
/** Hàng khách trả lại sau khi đã nhận. */
export type OrderReturn = {
  id: string
  at: string
  by?: string
  lines: OrderLine[]
  reason: string
  /** true: hàng còn tốt, nhập lại tồn bán được; false: hỏng, loại bỏ. */
  restocked: boolean
  refunded: number
}
/** Một dòng hàng theo lô; `lotCode` trống khi sản phẩm không quản lý theo lô. */
export type LotLine = { productId: string; name: string; unit: string; lotCode?: string; expiryDate?: string; quantity: number }
/** Một lần xuất kho đi giao (DISPATCH): xuất toàn bộ hàng của đơn, ghi theo lô FEFO. */
export type StockDispatch = { at: string; by?: string; tripId?: string; lines: LotLine[] }
/** Kiểm hàng mang về sau khi giao thất bại: chỉ phần bán lại được mới nhập lại kho (RETURN). */
export type ReturnInspection = { at: string; by?: string; note?: string; lines: (LotLine & { sellable: number; damaged: number })[] }

/** Vỏ bình bàn giao kèm đơn. */
export type OrderBottles = { delivered: number; returned: number; deposit: number }

export type Order = {
  paymentBalance?: { paid: number; due: number; refundDue: number }
  id: string
  /** Mã hiển thị khi khác `id` (tài khoản thật: orderCode của BE). */
  code?: string
  /** Trạng thái thanh toán do BE trả về; bản dùng thử tính từ các phiếu thu. */
  paymentStatusLabel?: string
  /** Hồ sơ khách gắn với đơn; khách vãng lai không có. */
  customerId?: string
  customer: string
  phone: string
  address: string
  /** Khu vực giao (tài khoản thật: deliveryArea của BE). */
  area?: string
  items: string
  total: number
  time: string
  status: OrderStatus
  method: 'Tại quầy' | 'Giao tận nơi'
  channel: 'Tại quầy' | 'Điện thoại' | 'Tin nhắn' | 'Website'
  lines: OrderLine[]
  deliveryFee: number
  /** Số tiền giảm đã trừ vào `total` (tài khoản thật: discountAmount của BE). */
  discount?: number
  /** Lầu giao bằng thang bộ (0: tầng trệt hoặc có thang máy), dùng tính phụ thu. */
  floor?: number
  appointment?: string
  /** Cuối khung giờ giao khách chọn; không có khi hẹn một mốc giờ. */
  appointmentUntil?: string
  note?: string
  payments: Payment[]
  history: OrderEvent[]
  stockReserved: boolean
  bottles?: OrderBottles
  /** Thời điểm khách nhận hàng (giao thành công hoặc nhận tại quầy). */
  deliveredAt?: string
  /** Đơn chưa xong và lần giao gần nhất thất bại (BE: lastAttemptFailed); trạng thái vẫn là trạng thái cũ, ví dụ Đang giao. */
  lastAttemptFailed?: boolean
  returns?: OrderReturn[]
  dispatches?: StockDispatch[]
  returnInspections?: ReturnInspection[]
  /** Mã bí mật trong liên kết tra cứu gửi cho khách. */
  trackingToken?: string
}

export const paidAmount = (order: Order) =>
  order.paymentBalance?.paid ?? order.payments.reduce((sum, payment) => sum + (payment.refund ? -payment.amount : payment.amount), 0)
export const amountDue = (order: Order) => order.paymentBalance?.due ?? Math.max(0, order.total - paidAmount(order))
/**
 * Ưu tiên số dư API cho chứng từ; màn hình chỉ có trạng thái giữ cách hiển thị an toàn
 * khi chưa biết số tiền đã thu của đơn thanh toán một phần.
 */
export const knownAmountDue = (order: Order): number | null => {
  if (order.paymentBalance) return order.paymentBalance.due
  if (order.paymentStatusLabel === undefined) return amountDue(order)
  if (order.paymentStatusLabel === 'Chưa thanh toán') return order.total
  return order.paymentStatusLabel === 'Thanh toán một phần' ? null : 0
}
export const paymentLabel = (order: Order) =>
  order.paymentStatusLabel ??
  (order.status === 'Đã hủy'
    ? 'Đã hủy'
    : amountDue(order) === 0
      ? 'Đã thanh toán'
      : paidAmount(order) > 0
        ? 'Thanh toán một phần'
        : 'Chưa thanh toán')

/** Số bình (có vỏ luân chuyển) trong đơn. */
export const jugCount = (order: Pick<Order, 'lines'>) =>
  order.lines.filter((line) => line.unit === 'Bình').reduce((sum, line) => sum + line.quantity, 0)

/** Tên hiển thị cho đơn không có tên người nhận. */
export const walkInName = 'Khách tại quầy'

export const createdAtOf = (order: Pick<Order, 'history'>) => order.history[0]?.at

/** Lúc đặt đơn: nhãn ngắn theo ngày ("Hôm qua 13:10") và ngày giờ đầy đủ cho tooltip; thiếu thời điểm thì dùng giờ có sẵn. */
export const orderedAtOf = (order: Pick<Order, 'history' | 'time'>) => {
  const at = createdAtOf(order)
  return at ? { label: relativeDateTime(at), full: new Date(at).toLocaleString('vi-VN') } : { label: order.time, full: order.time }
}

/** Giao thất bại nhưng chưa kiểm hàng mang về thì chưa được hủy hay giao lại. */
export const awaitingReturnInspection = (order: Order) => {
  if (order.status !== 'Giao thất bại') return false
  const lastDispatch = order.dispatches?.at(-1)?.at
  return !(order.returnInspections ?? []).some((inspection) => !lastDispatch || inspection.at >= lastDispatch)
}

export type DeliveryAttempt = { at: string; by?: string; success: boolean; reason?: string }

/** Giá trị hàng đã nhận trả lại. */
export const returnedValue = (order: Pick<Order, 'returns'>) =>
  (order.returns ?? []).flatMap((item) => item.lines).reduce((sum, line) => sum + line.quantity * line.unitPrice, 0)

const OPEN_DELIVERY: OrderStatus[] = ['Chờ xác nhận', 'Đã xác nhận', 'Đang chuẩn bị', 'Đang giao', 'Giao thất bại']

/** Số phút trễ so với giờ hẹn (đơn hẹn theo khung thì so với cuối khung): đơn chưa giao tính tới hiện tại, đơn đã giao tính tới lúc nhận. 0 nếu đúng hẹn. */
export function minutesLate(order: Order, now = Date.now()) {
  if (order.method !== 'Giao tận nơi' || !order.appointment || order.status === 'Đã hủy') return 0
  const due = Date.parse(deliveryDeadline(order.appointment, order.appointmentUntil)!)
  const end = OPEN_DELIVERY.includes(order.status) ? now : order.deliveredAt ? Date.parse(order.deliveredAt) : due
  return Math.max(0, Math.floor((end - due) / 60_000))
}

/** Đơn giao chưa xong đã quá giờ hẹn, cần ưu tiên hoặc báo khách. */
export const isOverdue = (order: Order, now = Date.now()) => OPEN_DELIVERY.includes(order.status) && minutesLate(order, now) > 0

/** Giờ hẹn của đơn giao chưa xong; `tone` đỏ khi đã trễ, cam khi còn dưới 1 giờ. Không có hẹn hoặc đã giao xong thì null. */
export function appointmentOf(order: Order, now = Date.now()) {
  if (order.method !== 'Giao tận nơi' || !order.appointment || !OPEN_DELIVERY.includes(order.status)) return null
  const minutesLeft = (Date.parse(deliveryDeadline(order.appointment, order.appointmentUntil)!) - now) / 60_000
  const tone = isOverdue(order, now) ? 'danger' : minutesLeft <= 60 ? 'warning' : 'muted'
  return {
    label: `Hẹn ${withWindowEnd(relativeDateTime(order.appointment, new Date(now)), order.appointmentUntil)}`,
    full: formatDeliveryWindow(order.appointment, order.appointmentUntil),
    tone,
  } as const
}

export type TimingTone = 'normal' | 'muted' | 'warning' | 'danger'

/**
 * Cột "Hẹn giao": dòng chính là lúc cần giao (giờ hẹn, "Giao sớm nhất", hoặc lúc đã giao), dòng phụ là lúc đặt;
 * đơn chờ xác nhận thì dòng phụ là thời gian khách đã chờ để gọi lại kịp.
 */
export function deliveryTimingOf(order: Order, now = Date.now()) {
  const created = createdAtOf(order)
  const appointment = appointmentOf(order, now)
  const open = OPEN_DELIVERY.includes(order.status)
  const main: { label: string; tone: TimingTone; title?: string } =
    order.method !== 'Giao tận nơi'
      ? { label: 'Tại quầy', tone: 'muted' }
      : appointment
        ? {
            label: withWindowEnd(relativeDateTime(order.appointment!, new Date(now)), order.appointmentUntil),
            tone: appointment.tone === 'muted' ? 'normal' : appointment.tone,
            title: `Hẹn giao ${appointment.full}`,
          }
        : open
          ? { label: 'Giao sớm nhất', tone: 'normal', title: 'Khách không hẹn giờ' }
          : order.deliveredAt
            ? {
                label: `Đã giao ${relativeDateTime(order.deliveredAt, new Date(now))}`,
                tone: 'muted',
                title: new Date(order.deliveredAt).toLocaleString('vi-VN'),
              }
            : { label: '—', tone: 'muted' }
  const waited = created && order.status === 'Chờ xác nhận' ? Math.max(0, Math.floor((now - Date.parse(created)) / 60_000)) : null
  const sub = {
    label: waited !== null ? `chờ ${lateLabel(waited)}` : created ? `đặt ${relativeDateTime(created, new Date(now))}` : `đặt ${order.time}`,
    title: `Đặt lúc ${orderedAtOf(order).full}`,
  }
  return { main, sub }
}

/**
 * Mức ưu tiên xử lý, cùng thứ tự với danh sách phân trang ở BE (OrderQueryRepository):
 * 0 giao thất bại, 1 quá giờ hẹn, 2 chờ xác nhận, 3 đang xử lý, 4 đã giao còn nợ, 5 xong/hủy.
 */
export function orderPriority(order: Order, now = Date.now()) {
  if (order.status === 'Giao thất bại' || order.lastAttemptFailed) return 0
  if (isOverdue(order, now)) return 1
  if (order.status === 'Chờ xác nhận') return 2
  if (OPEN_DELIVERY.includes(order.status)) return 3
  if (order.status === 'Đã giao' && amountDue(order) > 0) return 4
  return 5
}

/**
 * Thứ tự mặc định của bảng Đơn hàng: mức ưu tiên trước; trong mức, việc cần làm sớm nhất trước, tính theo giờ hẹn
 * hoặc lúc đặt nếu không hẹn (đơn "giao sớm nhất" cần làm ngay từ lúc đặt). Đơn đã xong/hủy mới nhất trước.
 */
export function compareOrderPriority(a: Order, b: Order, now = Date.now()) {
  const rankA = orderPriority(a, now)
  const rankB = orderPriority(b, now)
  if (rankA !== rankB) return rankA - rankB
  const createdA = createdAtOf(a) ?? a.time
  const createdB = createdAtOf(b) ?? b.time
  if (rankA === 5) return createdB.localeCompare(createdA)
  return (a.appointment ?? createdA).localeCompare(b.appointment ?? createdB) || createdA.localeCompare(createdB)
}

/** Sắp xếp "Hẹn giao": đơn chưa xong lên trước theo giờ cần giao (hẹn, hoặc lúc đặt nếu không hẹn); đơn đã xong theo lúc đặt mới nhất. */
export function compareDeliveryDue(a: Order, b: Order) {
  const openA = OPEN_DELIVERY.includes(a.status)
  const openB = OPEN_DELIVERY.includes(b.status)
  if (openA !== openB) return openA ? -1 : 1
  const createdA = createdAtOf(a) ?? a.time
  const createdB = createdAtOf(b) ?? b.time
  if (!openA) return createdB.localeCompare(createdA)
  return (a.appointment ?? createdA).localeCompare(b.appointment ?? createdB)
}

/** Thời gian chờ ngắn gọn: dưới 1 ngày theo giờ/phút, từ 1 ngày trở lên chỉ ghi số ngày. */
/** Từ 1 ngày trở lên chỉ ghi số ngày: "20 ngày" dễ đọc hơn "493 giờ 29 phút". */
export const lateLabel = (minutes: number) => {
  if (minutes >= 1440) return `${Math.floor(minutes / 1440)} ngày`
  return minutes >= 60 ? `${Math.floor(minutes / 60)} giờ ${minutes % 60 ? `${minutes % 60} phút` : ''}`.trim() : `${minutes} phút`
}

/** Thông tin đơn khách xem được trên trang tra cứu. */
export type PublicOrder = Pick<
  Order,
  | 'id'
  | 'customer'
  | 'address'
  | 'status'
  | 'method'
  | 'lines'
  | 'deliveryFee'
  | 'total'
  | 'appointment'
  | 'appointmentUntil'
  | 'deliveredAt'
  | 'trackingToken'
> & {
  paid: number
  due: number
  createdAt?: string
  /** Cách khách chọn trả tiền (đơn web); thiếu thì coi như chưa rõ và vẫn cho chuyển khoản. */
  paymentMethod?: 'COD' | 'TRANSFER'
  /** Khách báo chưa có vỏ khi đặt: cọc vỏ thu riêng khi giao, không nằm trong tổng đơn. */
  depositRequested?: boolean
}
