import dayjs from 'dayjs'
import { deliveryWards } from '@/shared/address/hcmWards'
import { api } from '@/shared/api/client'
import { slotOf, slotStarted } from '@/shared/utils/deliveryWindow'
import { normalizeSearch } from '@/shared/utils/search'
import type { IntakeLine, IntakeValues } from './orderIntake'
import type { IntakeProduct } from './useOrderIntake'

type ManualOrderPreview = {
  parsed: {
    recipientName: string | null
    recipientPhone: string | null
    deliveryAddress: string | null
    deliveryArea: string | null
    requestedAt: string | null
    requestedUntil: string | null
    note: string | null
    startTime: string | null
    endTime: string | null
  }
  items: {
    productText: string
    quantity: number
    productId: number | null
    warning: string | null
  }[]
}

export function previewManualOrder(content: string) {
  return api.post<ManualOrderPreview>('/admin/message-orders/preview', { content })
}

export function manualIntakeValues(preview: ManualOrderPreview, products: IntakeProduct[]) {
  const { parsed, items } = preview
  const values: Partial<IntakeValues> = { channel: 'Tin nhắn', method: 'Giao tận nơi' }
  const warnings: string[] = []
  const phone = parsed.recipientPhone?.replace(/[\s().-]/g, '')
  if (phone && /^(0|\+84)[0-9]{9,10}$/.test(phone)) values.phone = phone
  else warnings.push('Kiểm tra và bổ sung số điện thoại người nhận.')

  if (parsed.recipientName?.trim()) values.customer = parsed.recipientName.trim()
  else warnings.push('Kiểm tra và bổ sung tên người nhận.')

  if (parsed.deliveryAddress?.trim()) values.address = parsed.deliveryAddress.trim()
  else warnings.push('Kiểm tra và bổ sung địa chỉ giao hàng.')

  if (parsed.deliveryArea?.trim()) {
    const wardKey = (value: string) => normalizeSearch(value).replace(/^(phuong|xa) /, '')
    const matches = deliveryWards.filter((ward) => wardKey(ward) === wardKey(parsed.deliveryArea!))
    if (matches.length === 1) values.area = matches[0]
    else warnings.push('Kiểm tra và chọn lại phường/xã giao hàng.')
  }

  if (parsed.note?.trim()) values.note = parsed.note.trim()
  if (parsed.requestedAt || parsed.requestedUntil || parsed.startTime || parsed.endTime) {
    const date = parsed.requestedAt?.slice(0, 10)
    const from = date && parsed.startTime ? dayjs(`${date}T${parsed.startTime}`).toISOString() : parsed.requestedAt
    const until = date && parsed.endTime ? dayjs(`${date}T${parsed.endTime}`).toISOString() : parsed.requestedUntil
    const window = slotOf(from, until)
    if (window && !slotStarted(window.date, window.key)) {
      values.deliveryDate = window.date
      values.slot = window.key
    } else {
      warnings.push('Kiểm tra và chọn ngày, khung giờ giao phù hợp trong form.')
    }
  }

  const lines: IntakeLine[] = []
  const matchedLines = new Map<string, IntakeLine>()
  for (const item of items) {
    const product = products.find((entry) => entry.id === String(item.productId))
    if (!product?.sellable) {
      const warning = item.warning ?? 'Sản phẩm hiện không khả dụng. Chọn sản phẩm phù hợp.'
      warnings.push(`${item.productText}: ${warning}`)
      lines.push({ quantity: item.quantity })
      continue
    }

    const previous = matchedLines.get(product.id)
    if (previous) {
      previous.quantity = (previous.quantity ?? 0) + item.quantity
    } else {
      const line = { productId: product.id, quantity: item.quantity }
      matchedLines.set(product.id, line)
      lines.push(line)
    }
  }

  if (lines.length) values.lines = lines
  else warnings.push('Kiểm tra và bổ sung sản phẩm đặt hàng.')

  return { values, warnings }
}
