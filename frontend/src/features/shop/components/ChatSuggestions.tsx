import { useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Button } from 'antd'
import { CalendarClock, MapPin } from 'lucide-react'
import { useAuth } from '@/features/auth/useAuth'
import { hasWard, isEditable, missingParts, nextSlots } from '../chatDraft'
import { accountKey, customerAccountApi } from '../customerAccountApi'
import type { OrderDraft } from '../messageOrderApi'

type Props = {
  draft: OrderDraft
  onPick: (patch: Partial<OrderDraft>) => void
  /** Gọi khi các nút vừa hiện ra (sổ địa chỉ tải xong sau tin nhắn), để khung chat cuộn tới. */
  onShow: () => void
}

/** Trả lời nhanh cho phần đơn còn thiếu: địa chỉ đã lưu và các khung giờ gần nhất. Bấm là điền thẳng vào đơn nháp. */
export function ChatSuggestions({ draft, onPick, onShow }: Props) {
  const { user } = useAuth()
  const missing = missingParts(draft)
  const needsAddress = isEditable(draft) && missing.has('address')
  const needsTime = isEditable(draft) && missing.has('time')
  const book = useQuery({
    queryKey: [...accountKey(user?.email), 'addresses'],
    queryFn: customerAccountApi.addresses,
    enabled: needsAddress,
  })
  const addresses = needsAddress
    ? [...(book.data ?? [])]
        .filter((item) => hasWard(item.area))
        .sort((a, b) => Number(b.isDefault) - Number(a.isDefault))
        .slice(0, 2)
    : []
  const count = addresses.length + (needsTime ? 1 : 0)
  useEffect(() => {
    if (count) onShow()
  }, [count, onShow])
  if (!count) return null
  return (
    <div className="chat-suggestions" aria-label="Trả lời nhanh">
      {addresses.map((item) => (
        <Button
          key={item.id}
          icon={<MapPin size={15} />}
          title={`${item.addressLine}, ${item.area}`}
          onClick={() =>
            onPick({
              deliveryAddress: item.addressLine,
              deliveryArea: item.area,
              // Khách đã nhắn tên hay số khác thì giữ theo tin nhắn.
              recipientName: draft.recipientName || item.recipientName,
              recipientPhone: draft.recipientPhone || item.recipientPhone,
            })
          }
        >
          <span>{item.addressLine}</span>
        </Button>
      ))}
      {needsTime &&
        nextSlots(3).map((slot) => (
          <Button
            key={slot.from}
            icon={<CalendarClock size={15} />}
            onClick={() => onPick({ requestedDeliveryAt: slot.from, requestedDeliveryUntil: slot.until })}
          >
            {slot.label}
          </Button>
        ))}
    </div>
  )
}
