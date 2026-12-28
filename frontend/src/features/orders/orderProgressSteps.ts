import type { LiveOrder } from '@/features/live/orderApi'

export function progressSteps(order: Pick<LiveOrder, 'status' | 'fulfillmentType'>) {
  const states = [
    'PENDING',
    'CONFIRMED',
    // Đơn tại quầy bàn giao ngay sau khi xác nhận; chỉ đơn cũ mới còn dừng ở bước chuẩn bị.
    ...(order.fulfillmentType === 'DELIVERY' || order.status === 'PREPARING' ? ['PREPARING'] : []),
    ...(order.fulfillmentType === 'DELIVERY' ? ['OUT_FOR_DELIVERY'] : []),
    'DELIVERED',
  ] as LiveOrder['status'][]
  return { states, current: order.status === 'COMPLETED' ? states.length - 1 : states.indexOf(order.status) }
}
