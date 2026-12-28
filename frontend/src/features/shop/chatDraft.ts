import dayjs, { type Dayjs } from 'dayjs'
import { deliveryWards } from '@/shared/address/hcmWards'
import { DELIVERY_SLOTS, slotStarted, slotWindow, type DeliverySlotKey } from '@/shared/utils/deliveryWindow'
import { normalizeSearch } from '@/shared/utils/search'
import type { DraftItem, DraftUpdate, OrderDraft } from './messageOrderApi'

/** Khớp giới hạn của backend: số sản phẩm trong một nháp và số lượng mỗi sản phẩm. */
export const MAX_DRAFT_ITEMS = 20
export const MAX_QUANTITY = 1000

const PHONE = /^(?:0\d{9,10}|\+84\d{9,10})$/

export type DraftPart = 'items' | 'address' | 'time' | 'recipient'

export const isEditable = (draft: Pick<OrderDraft, 'status'>) => draft.status === 'READY' || draft.status === 'NEEDS_INFO'
export const hasWard = (area?: string | null) => Boolean(area && deliveryWards.includes(area))

const partWords: [DraftPart, RegExp][] = [
  ['items', /san pham/],
  ['address', /dia chi|phuong|khu vuc/],
  ['recipient', /ten nguoi|dien thoai/],
  ['time', /gio|ngay/],
]

/** Câu "còn thiếu" của backend thuộc dòng nào trong đơn, để tô đúng dòng đó. */
export function missingParts(draft: Pick<OrderDraft, 'missingInformation'>): Set<DraftPart> {
  const parts = new Set<DraftPart>()
  for (const info of draft.missingInformation) {
    const text = normalizeSearch(info)
    const match = partWords.find(([, words]) => words.test(text))
    if (match) parts.add(match[0])
  }
  return parts
}

const hintWords: [RegExp, string][] = [
  [/san pham/, '[Số lượng] [Sản phẩm]'],
  [/ten nguoi/, '[Tên]'],
  [/dien thoai/, '[SĐT]'],
  [/dia chi/, '[Địa chỉ]'],
  [/phuong|khu vuc/, '[Phường]'],
  [/^ngay giao$/, '[Ngày giao]'],
  [/^khung gio/, '[Từ giờ - đến giờ]'],
  [/gio|ngay/, '[Ngày giao], [Từ giờ - đến giờ]'],
]

/** Chữ mờ trong ô chat: cú pháp cho đúng những phần đơn còn thiếu; chưa có đơn thì là cú pháp đặt hàng. */
export function composerHint(draft: Pick<OrderDraft, 'status' | 'missingInformation'> | null): string {
  if (!draft || !isEditable(draft)) return '[Số lượng] [Sản phẩm], [Địa chỉ], [Ngày giao], [Từ giờ - đến giờ]'
  const hints = draft.missingInformation.flatMap((info) => {
    const text = normalizeSearch(info)
    return hintWords.find(([words]) => words.test(text))?.[1] ?? []
  })
  return hints.join(', ') || 'Nhập tin nhắn…'
}

/** Dữ liệu gửi đi khi lưu nháp. SĐT hay phường không hợp lệ thì để trống: backend từ chối cả lần lưu nếu gửi nguyên. */
export function toDraftUpdate(draft: OrderDraft): DraftUpdate {
  const phone = draft.recipientPhone?.replace(/[\s().-]/g, '') ?? ''
  return {
    recipientName: draft.recipientName ?? '',
    recipientPhone: PHONE.test(phone) ? phone : null,
    deliveryAddress: draft.deliveryAddress ?? '',
    deliveryArea: hasWard(draft.deliveryArea) ? draft.deliveryArea : '',
    requestedDeliveryAt: draft.requestedDeliveryAt,
    requestedDeliveryUntil: draft.requestedDeliveryUntil,
    note: draft.note ?? '',
    items: draft.items.map(({ productId, quantity }) => ({ productId, quantity })),
    stairFloor: draft.stairFloor ?? 0,
  }
}

export const itemsTotal = (items: DraftItem[]) => items.reduce((sum, item) => sum + item.unitPrice * item.quantity, 0)

export const withQuantity = (items: DraftItem[], productId: number, quantity: number) =>
  items.map((item) => (item.productId === productId ? { ...item, quantity, lineTotal: item.unitPrice * quantity } : item))

/** Thêm một sản phẩm; đã có trong nháp thì tăng số lượng. */
export function withProduct(items: DraftItem[], product: { id: string; name: string; price: number }) {
  const productId = Number(product.id)
  const current = items.find((item) => item.productId === productId)
  if (current) return withQuantity(items, productId, Math.min(MAX_QUANTITY, current.quantity + 1))
  return [...items, { productId, productName: product.name, quantity: 1, unitPrice: product.price, lineTotal: product.price }]
}

export type SlotSuggestion = { label: string; from: string; until: string; key: DeliverySlotKey }

/** Những khung giờ gần nhất còn đặt được, ghi theo cách nói thường ngày: "Chiều nay", "Sáng mai". */
export function nextSlots(count: number, now: Dayjs = dayjs()): SlotSuggestion[] {
  const slots: SlotSuggestion[] = []
  for (const [offset, day] of ['nay', 'mai', 'mốt'].entries()) {
    const date = now.add(offset, 'day')
    for (const slot of DELIVERY_SLOTS) {
      if (slots.length === count) return slots
      if (slotStarted(date, slot.key, now)) continue
      const { from, until } = slotWindow(date, slot.key)
      slots.push({ label: `${slot.label} ${day}`, from: from.toISOString(), until: until.toISOString(), key: slot.key })
    }
  }
  return slots
}
