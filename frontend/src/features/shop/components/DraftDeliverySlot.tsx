import { useState } from 'react'
import { DatePicker, Radio } from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { ChevronRight } from 'lucide-react'
import {
  DELIVERY_SLOTS,
  slotOf,
  slotStarted,
  slotText,
  slotWindow,
  withWindowEnd,
  type DeliverySlotKey,
} from '@/shared/utils/deliveryWindow'

type Props = {
  at: string | null
  until: string | null
  disabled?: boolean
  /** Chỉ gọi khi đã có đủ ngày và khung giờ. */
  onChange: (at: string, until: string) => void
}

/**
 * Chọn ngày và khung giờ giao của đơn nháp, cùng kiểu với trang đặt hàng; bấm OK là lưu.
 * Giờ khách nhắn không khớp khung nào thì giữ nguyên tới khi chọn lại.
 */
export function DraftDeliverySlot({ at, until, disabled, onChange }: Props) {
  const [date, setDate] = useState<Dayjs | null>(at ? dayjs(at) : null)
  const [slot, setSlot] = useState<DeliverySlotKey | undefined>(slotOf(at, until)?.key)
  const [changed, setChanged] = useState(false)
  // Lựa chọn trong lịch, chỉ áp dụng khi bấm OK.
  const [pendingDate, setPendingDate] = useState<Dayjs | null>(null)
  const [pendingSlot, setPendingSlot] = useState<DeliverySlotKey>()

  const missingSlot = changed && !slot
  const slotOption = DELIVERY_SLOTS.find((item) => item.key === slot)
  const timeText = slotOption ? slotText(slotOption) : !changed && at ? withWindowEnd(dayjs(at).format('HH:mm'), until) : ''

  return (
    <div className="draft-slot">
      <DatePicker
        aria-label="Ngày và khung giờ giao"
        variant="borderless"
        suffixIcon={<ChevronRight size={16} aria-hidden />}
        classNames={{ popup: { root: 'draft-slot-popup' } }}
        needConfirm
        inputReadOnly
        allowClear={false}
        disabled={disabled}
        status={missingSlot ? 'error' : undefined}
        placeholder="Chọn ngày và giờ giao"
        value={date}
        // Năm nay thì bỏ năm cho vừa dòng trên điện thoại.
        format={(value) => `${value.format(value.isSame(dayjs(), 'year') ? 'DD/MM' : 'DD/MM/YYYY')}${timeText ? ` · ${timeText}` : ''}`}
        // Hôm nay hết khung thì không chọn được nữa.
        disabledDate={(day) =>
          day.isBefore(dayjs(), 'day') || (day.isSame(dayjs(), 'day') && DELIVERY_SLOTS.every((item) => slotStarted(day, item.key)))
        }
        onOpenChange={(open) => {
          if (!open) return
          setPendingDate(date)
          setPendingSlot(slot)
        }}
        onCalendarChange={(value) => {
          const day = (Array.isArray(value) ? value[0] : value) ?? null
          setPendingDate(day)
          // Đổi sang ngày mà khung đang chọn đã qua thì bỏ khung đó.
          if (day && pendingSlot && slotStarted(day, pendingSlot)) setPendingSlot(undefined)
        }}
        onOk={(value) => {
          const day = (Array.isArray(value) ? value[0] : value) ?? pendingDate
          if (!day) return
          setDate(day)
          const nextSlot = pendingSlot && !slotStarted(day, pendingSlot) ? pendingSlot : undefined
          setSlot(nextSlot)
          setChanged(true)
          if (!nextSlot) return
          const { from, until: end } = slotWindow(day, nextSlot)
          onChange(from.toISOString(), end.toISOString())
        }}
        // Lịch bên trái, cột khung giờ bên phải (điện thoại thì xuống dưới lịch).
        panelRender={(panel) => (
          <div className="af-checkout-slot-panel">
            {panel}
            <Radio.Group
              className="af-checkout-slots"
              aria-label="Khung giờ"
              value={pendingSlot}
              onChange={(event) => setPendingSlot(event.target.value)}
              options={DELIVERY_SLOTS.map((item) => ({
                value: item.key,
                label: slotText(item),
                disabled: !pendingDate || slotStarted(pendingDate, item.key),
              }))}
            />
          </div>
        )}
        style={{ width: '100%' }}
      />
      {missingSlot && (
        <span role="alert" className="draft-slot-error">
          Chọn khung giờ nhận hàng.
        </span>
      )}
    </div>
  )
}
