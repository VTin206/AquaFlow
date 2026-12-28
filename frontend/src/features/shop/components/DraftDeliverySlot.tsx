import { useState } from 'react'
import { DatePicker, Radio } from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import {
  DELIVERY_SLOTS,
  slotOf,
  slotStarted,
  slotText,
  slotWindow,
  withWindowEnd,
  type DeliverySlotKey,
} from '@/shared/utils/deliveryWindow'

type Props = { at: string | null; until: string | null; disabled?: boolean; onChange: () => void }

/**
 * Chọn ngày và khung giờ giao của đơn nháp, cùng kiểu với trang đặt hàng.
 * Giá trị gửi đi nằm trong input ẩn để form đơn nháp đọc; giờ khách nhắn không khớp khung nào thì giữ nguyên tới khi chọn lại.
 */
export function DraftDeliverySlot({ at, until, disabled, onChange }: Props) {
  const [date, setDate] = useState<Dayjs | null>(at ? dayjs(at) : null)
  const [slot, setSlot] = useState<DeliverySlotKey | undefined>(slotOf(at, until)?.key)
  const [changed, setChanged] = useState(false)
  // Lựa chọn trong lịch, chỉ áp dụng khi bấm OK.
  const [pendingDate, setPendingDate] = useState<Dayjs | null>(null)
  const [pendingSlot, setPendingSlot] = useState<DeliverySlotKey>()

  const chosen = changed && date && slot ? slotWindow(date, slot) : undefined
  const missingSlot = changed && !slot
  const slotOption = DELIVERY_SLOTS.find((item) => item.key === slot)
  const timeText = slotOption ? slotText(slotOption) : !changed && at ? withWindowEnd(dayjs(at).format('HH:mm'), until) : ''

  return (
    <div className="draft-slot">
      <label htmlFor="draft-delivery-slot">Ngày và khung giờ giao</label>
      <DatePicker
        id="draft-delivery-slot"
        needConfirm
        inputReadOnly
        allowClear={false}
        disabled={disabled}
        status={missingSlot ? 'error' : undefined}
        placeholder="Chọn ngày và khung giờ"
        value={date}
        format={(value) => `${value.format('DD/MM/YYYY')}${timeText ? ` · ${timeText}` : ''}`}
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
          setSlot(pendingSlot && !slotStarted(day, pendingSlot) ? pendingSlot : undefined)
          setChanged(true)
          onChange()
        }}
        // Lịch bên trái, cột khung giờ bên phải (điện thoại thì xuống dưới lịch).
        // Chặn onChange nổi lên form: mới chọn trong lịch mà chưa bấm OK thì đơn nháp chưa đổi.
        panelRender={(panel) => (
          <div className="af-checkout-slot-panel" onChange={(event) => event.stopPropagation()}>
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
      <input type="hidden" name="requestedDeliveryAt" value={changed ? (chosen?.from.toISOString() ?? '') : (at ?? '')} />
      <input type="hidden" name="requestedDeliveryUntil" value={changed ? (chosen?.until.toISOString() ?? '') : (until ?? '')} />
      {missingSlot && <input type="hidden" name="deliverySlotMissing" value="1" />}
    </div>
  )
}
