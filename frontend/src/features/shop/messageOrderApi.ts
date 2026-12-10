import { api } from '@/shared/api/client'

export type ChatMessage = { id: number; direction: 'INBOUND' | 'OUTBOUND'; content: string; createdAt: string }
export type DraftItem = { productId: number; productName: string; quantity: number; unitPrice: number; lineTotal: number }
export type OrderDraft = {
  id: number
  channel: 'WEBSITE' | 'ZALO'
  status: 'NEEDS_INFO' | 'READY' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED'
  recipientName: string | null
  recipientPhone: string | null
  deliveryAddress: string | null
  deliveryArea: string | null
  requestedDeliveryAt: string | null
  requestedDeliveryUntil: string | null
  note: string | null
  phoneVerified: boolean
  confirmedOrderId: number | null
  expiresAt: string
  updatedAt: string
  items: DraftItem[]
  subtotal: number
  missingInformation: string[]
  productQuestions: string[]
  /** Số tầng đi thang bộ (0 = không đi thang bộ), dùng tính phí giao như đơn đặt trên web. */
  stairFloor: number
  deliveryFee: number
  total: number
}
export type DraftUpdate = Pick<
  OrderDraft,
  'recipientName' | 'recipientPhone' | 'deliveryAddress' | 'deliveryArea' | 'requestedDeliveryAt' | 'requestedDeliveryUntil' | 'note'
> & { items: { productId: number; quantity: number }[]; stairFloor: number }
export const messageOrderApi = {
  history: () => api.get<ChatMessage[]>('/message-orders/messages'),
  send: (content: string) => api.post<ChatMessage[]>('/message-orders/messages', { content }),
  drafts: () => api.get<OrderDraft[]>('/message-orders/drafts'),
  draft: (id: number) => api.get<OrderDraft>(`/message-orders/drafts/${id}`),
  update: (id: number, body: DraftUpdate) => api.put<OrderDraft>(`/message-orders/drafts/${id}`, body),
  confirm: (id: number, review: Pick<OrderDraft, 'updatedAt' | 'subtotal' | 'total'>) =>
    api.post<{ draft: OrderDraft; order: { orderCode: string; status: string } }>(`/message-orders/drafts/${id}/confirm`, review),
  cancel: (id: number) => api.post<OrderDraft>(`/message-orders/drafts/${id}/cancel`),
}
