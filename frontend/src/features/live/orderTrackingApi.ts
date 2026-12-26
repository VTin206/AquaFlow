import { api } from '@/shared/api/client'
import type { OrderStatus, PublicOrder } from '@/features/orders/types'
import { orderStatusLabels, type LiveOrder } from './orderApi'
import type { PaymentRequest } from './paymentApi'

/** Theo PublicOrderResponse của OrderTrackingController: không có id nội bộ, số điện thoại đã che. */
export type LiveTrackedOrder = {
  orderCode: string
  status: LiveOrder['status']
  fulfillmentType: LiveOrder['fulfillmentType']
  paymentStatus: LiveOrder['paymentStatus']
  /** Cách khách chọn trả tiền; null/thiếu ở đơn cũ hoặc đơn tại quầy. */
  paymentMethod?: LiveOrder['paymentMethod']
  deliveryFailed: boolean
  recipientName: string | null
  recipientPhone: string | null
  deliveryAddress: string | null
  deliveryArea: string | null
  requestedDeliveryAt: string | null
  /** Cuối khung giờ giao; null khi hẹn một mốc giờ requestedDeliveryAt. */
  requestedDeliveryUntil?: string | null
  subtotal: number
  discountAmount: number
  deliveryFee: number
  total: number
  paid: number
  due: number
  createdAt: string
  confirmedAt: string | null
  deliveredAt: string | null
  cancelledAt: string | null
  trackingToken: string
  /** Khách báo chưa có vỏ khi đặt; thiếu ở backend cũ. */
  depositRequested?: boolean
  items: { productId: number; productName: string; unit: string; quantity: number; unitPrice: number; lineTotal: number }[]
}

/**
 * Theo TrackedOrderSummary: một dòng khi tra bằng số điện thoại. Không có tên, địa chỉ, sản phẩm hay liên kết riêng,
 * mã đơn đã che (AF-••••QX); muốn xem chi tiết phải nhập đúng mã đơn (orderTrackingApi.lookup).
 */
export type LiveTrackedOrderSummary = Pick<
  LiveTrackedOrder,
  'status' | 'fulfillmentType' | 'paymentStatus' | 'deliveryFailed' | 'total' | 'paid' | 'due' | 'createdAt' | 'deliveredAt' | 'cancelledAt'
> & { maskedOrderCode: string }

export type TrackedOrderSummary = {
  /** Mã đơn đã che, chỉ để khách nhận ra đơn của mình. */
  maskedId: string
  status: OrderStatus
  method: PublicOrder['method']
  total: number
  paid: number
  due: number
  createdAt: string
}

/** Giao thất bại chưa có bước riêng ở BE: đơn vẫn ở trạng thái cũ, kèm cờ deliveryFailed. */
const statusOf = (order: Pick<LiveTrackedOrder, 'status' | 'deliveryFailed'>): OrderStatus => {
  if (order.deliveryFailed && ['OUT_FOR_DELIVERY', 'CONFIRMED'].includes(order.status)) return 'Giao thất bại'
  return orderStatusLabels[order.status] as OrderStatus
}

export const toPublicOrder = (order: LiveTrackedOrder): PublicOrder => ({
  id: order.orderCode,
  customer: order.recipientName ?? '',
  address: [order.deliveryAddress, order.deliveryArea].filter(Boolean).join(', '),
  status: statusOf(order),
  method: order.fulfillmentType === 'COUNTER' ? 'Tại quầy' : 'Giao tận nơi',
  lines: order.items.map((item) => ({
    productId: String(item.productId),
    name: item.productName,
    unit: item.unit,
    quantity: item.quantity,
    unitPrice: item.unitPrice,
  })),
  deliveryFee: order.deliveryFee,
  total: order.total,
  paid: order.paid,
  due: order.due,
  appointment: order.requestedDeliveryAt ?? undefined,
  appointmentUntil: order.requestedDeliveryUntil ?? undefined,
  createdAt: order.createdAt,
  deliveredAt: order.deliveredAt ?? undefined,
  trackingToken: order.trackingToken,
  paymentMethod: order.paymentMethod ?? undefined,
  depositRequested: order.depositRequested,
})

export const toTrackedOrderSummary = (order: LiveTrackedOrderSummary): TrackedOrderSummary => ({
  maskedId: order.maskedOrderCode,
  status: statusOf(order),
  method: order.fulfillmentType === 'COUNTER' ? 'Tại quầy' : 'Giao tận nơi',
  total: order.total,
  paid: order.paid,
  due: order.due,
  createdAt: order.createdAt,
})

export const orderTrackingApi = {
  /** Các đơn gần nhất đặt bằng số điện thoại này, mới nhất trước; chỉ có trạng thái, không có chi tiết. */
  lookupByPhone: async (phone: string) =>
    (await api.post<LiveTrackedOrderSummary[]>('/order-tracking/phone-lookups', { phone: phone.trim() })).map(toTrackedOrderSummary),
  /** Mã đơn + số điện thoại đặt hàng: trả đơn đầy đủ kèm liên kết riêng trackingToken. */
  lookup: async (orderCode: string, phone: string) =>
    toPublicOrder(
      await api.post<LiveTrackedOrder>('/order-tracking/lookups', { orderCode: orderCode.trim().toUpperCase(), phone: phone.trim() }),
    ),
  byToken: async (token: string) => toPublicOrder(await api.get<LiveTrackedOrder>(`/order-tracking/${encodeURIComponent(token)}`)),
  /** Mã thanh toán SePay của đơn cho khách vãng lai (cùng dạng với trang đơn của khách đăng nhập). */
  paymentRequest: (token: string) => api.get<PaymentRequest>(`/order-tracking/${encodeURIComponent(token)}/payment-request`),
}
