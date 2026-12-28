import { useState } from 'react'
import { Alert, Button, InputNumber, Popconfirm, Select, Space } from 'antd'
import { CalendarClock, ChevronRight, MapPin, Minus, Plus, ReceiptText, Trash2, UserRound } from 'lucide-react'
import dayjs from 'dayjs'
import { currency } from '@/shared/utils/format'
import { formatDeliveryWindow } from '@/shared/utils/deliveryWindow'
import { normalizeSearch } from '@/shared/utils/search'
import { hasWard, isEditable, itemsTotal, MAX_DRAFT_ITEMS, MAX_QUANTITY, missingParts, withProduct, withQuantity } from '../chatDraft'
import type { OrderDraft } from '../messageOrderApi'
import type { ShopProduct } from '../shopService'
import { CartThumb } from './CartThumb'
import { DraftDeliverySlot } from './DraftDeliverySlot'
import { DraftDetailsModal, type DetailsPart } from './DraftDetailsModal'

const statusLabels: Record<OrderDraft['status'], string> = {
  READY: 'Sẵn sàng đặt',
  NEEDS_INFO: 'Cần bổ sung',
  CONFIRMED: 'Đã tạo đơn',
  CANCELLED: 'Đã hủy',
  EXPIRED: 'Đã hết hạn',
}

type Props = {
  draft: OrderDraft | null
  catalog: ShopProduct[]
  /** Còn thay đổi chưa lưu xong: phí giao và tổng tiền đang chờ tính lại. */
  unsaved: boolean
  /** Đang gửi tin nhắn hoặc đang hủy, đặt hàng. */
  busy: boolean
  confirming: boolean
  onEdit: (patch: Partial<OrderDraft>, soon?: boolean) => void
  onConfirm: () => void
  onCancel: () => void
  onOpenOrder: (id: number) => void
}

/** Đơn nháp bên cạnh khung chat: sản phẩm cuộn ở giữa, tổng tiền và nút đặt hàng luôn nằm ở chân. */
export function ChatDraftPanel({ draft, catalog, unsaved, busy, confirming, onEdit, onConfirm, onCancel, onOpenOrder }: Props) {
  const [editing, setEditing] = useState<DetailsPart>()

  if (!draft)
    return (
      <div className="chat-empty">
        <ReceiptText size={34} strokeWidth={1.5} aria-hidden />
        <p>Chưa có đơn nháp</p>
      </div>
    )

  const editable = isEditable(draft)
  const missing = editable ? missingParts(draft) : new Set()
  const address = [draft.deliveryAddress, hasWard(draft.deliveryArea) ? draft.deliveryArea : ''].filter(Boolean).join(', ')
  const recipient = [draft.recipientName, draft.recipientPhone].filter(Boolean).join(' · ')
  const extras = [draft.stairFloor > 0 && `Thang bộ ${draft.stairFloor} tầng`, draft.note].filter(Boolean).join(' · ')
  const subtotal = itemsTotal(draft.items)
  const rowClass = (part: 'address' | 'time' | 'recipient') => `chat-draft-row${missing.has(part) ? ' is-missing' : ''}`

  return (
    <>
      <div className="chat-draft-body">
        <div className="chat-draft-meta">
          <span className={`chat-draft-state is-${draft.status.toLowerCase()}`}>{statusLabels[draft.status]}</span>
          <span>
            #{draft.id}
            {editable && ` · giữ đến ${dayjs(draft.expiresAt).format('HH:mm DD/MM')}`}
          </span>
          {editable && (
            <Popconfirm
              title="Hủy đơn nháp này?"
              okText="Hủy nháp"
              okButtonProps={{ danger: true }}
              cancelText="Giữ lại"
              onConfirm={onCancel}
            >
              <Button type="text" danger size="small" disabled={busy}>
                Hủy
              </Button>
            </Popconfirm>
          )}
        </div>

        {editable && draft.productQuestions.length > 0 && <Alert type="warning" showIcon title={draft.productQuestions.join(' ')} />}

        <ul className="af-shop-cart chat-draft-items">
          {draft.items.map((item) => {
            const product = catalog.find((entry) => Number(entry.id) === item.productId)
            return (
              <li key={item.productId}>
                <CartThumb product={product} />
                <div className="af-shop-cart-body">
                  <div className="af-shop-cart-head">
                    <strong>{item.productName}</strong>
                    {editable && (
                      <button
                        type="button"
                        className="af-shop-cart-remove"
                        aria-label={`Bỏ ${item.productName} khỏi đơn`}
                        title="Bỏ khỏi đơn"
                        disabled={busy}
                        onClick={() => onEdit({ items: draft.items.filter((line) => line.productId !== item.productId) })}
                      >
                        <Trash2 size={16} aria-hidden />
                      </button>
                    )}
                  </div>
                  <div className="af-shop-cart-foot">
                    {editable ? (
                      <Space.Compact size="small">
                        <Button
                          icon={<Minus size={13} />}
                          aria-label={`Bớt ${item.productName}`}
                          disabled={busy || item.quantity <= 1}
                          onClick={() => onEdit({ items: withQuantity(draft.items, item.productId, item.quantity - 1) }, true)}
                        />
                        <InputNumber
                          aria-label={`Số lượng ${item.productName}`}
                          min={1}
                          max={MAX_QUANTITY}
                          precision={0}
                          controls={false}
                          disabled={busy}
                          value={item.quantity}
                          onChange={(value) => value && onEdit({ items: withQuantity(draft.items, item.productId, value) }, true)}
                          className="af-shop-cart-qty"
                        />
                        <Button
                          icon={<Plus size={13} />}
                          aria-label={`Thêm ${item.productName}`}
                          disabled={busy || item.quantity >= MAX_QUANTITY}
                          onClick={() => onEdit({ items: withQuantity(draft.items, item.productId, item.quantity + 1) }, true)}
                        />
                      </Space.Compact>
                    ) : (
                      <span>× {item.quantity}</span>
                    )}
                    <span className="chat-draft-price">
                      {item.quantity > 1 && <small>{currency(item.unitPrice)}</small>}
                      <strong className="af-money">{currency(item.unitPrice * item.quantity)}</strong>
                    </span>
                  </div>
                </div>
              </li>
            )
          })}
        </ul>
        {editable && (
          <Select
            aria-label="Thêm sản phẩm"
            className={missing.has('items') ? 'is-missing' : undefined}
            // Chọn xong thì thêm luôn và ô trở lại trống để thêm món khác.
            value={null}
            placeholder="+ Thêm sản phẩm"
            disabled={busy || draft.items.length >= MAX_DRAFT_ITEMS}
            showSearch={{ filterOption: (input, option) => Boolean(option?.search.includes(normalizeSearch(input))) }}
            onChange={(id) => {
              const product = catalog.find((entry) => entry.id === id)
              if (product) onEdit({ items: withProduct(draft.items, product) })
            }}
            options={catalog
              .filter((product) => product.available !== false)
              .map((product) => ({
                value: product.id,
                label: `${product.name} · ${currency(product.price)}`,
                search: normalizeSearch(product.name),
              }))}
            notFoundContent="Không có sản phẩm này"
          />
        )}

        <div className="chat-draft-rows">
          <button type="button" className={rowClass('address')} disabled={!editable || busy} onClick={() => setEditing('address')}>
            <MapPin size={18} aria-hidden />
            <span className="chat-draft-label">Giao đến</span>
            <span className="chat-draft-value">
              {address || 'Chọn địa chỉ'}
              {extras && <small>{extras}</small>}
            </span>
            {editable && <ChevronRight size={16} aria-hidden />}
          </button>
          <div className={rowClass('time')}>
            <CalendarClock size={18} aria-hidden />
            <span className="chat-draft-label">Thời gian</span>
            {editable ? (
              <DraftDeliverySlot
                key={`${draft.requestedDeliveryAt}-${draft.requestedDeliveryUntil}`}
                at={draft.requestedDeliveryAt}
                until={draft.requestedDeliveryUntil}
                disabled={busy}
                onChange={(requestedDeliveryAt, requestedDeliveryUntil) => onEdit({ requestedDeliveryAt, requestedDeliveryUntil })}
              />
            ) : (
              <span className="chat-draft-value">
                {draft.requestedDeliveryAt ? formatDeliveryWindow(draft.requestedDeliveryAt, draft.requestedDeliveryUntil) : '—'}
              </span>
            )}
          </div>
          <button type="button" className={rowClass('recipient')} disabled={!editable || busy} onClick={() => setEditing('recipient')}>
            <UserRound size={18} aria-hidden />
            <span className="chat-draft-label">Người nhận</span>
            <span className="chat-draft-value">{recipient || 'Nhập tên và số điện thoại'}</span>
            {editable && <ChevronRight size={16} aria-hidden />}
          </button>
        </div>
      </div>

      <div className="chat-draft-foot">
        <div className="chat-draft-total">
          <strong>{unsaved ? 'Đang tính…' : currency(draft.total)}</strong>
          {!unsaved && (
            <small>
              Hàng {currency(subtotal)} + giao {currency(draft.deliveryFee)}
            </small>
          )}
        </div>
        {editable && (
          <Button
            type="primary"
            size="large"
            loading={confirming}
            disabled={busy || unsaved || draft.status !== 'READY'}
            onClick={onConfirm}
          >
            Đặt hàng
          </Button>
        )}
        {draft.confirmedOrderId && (
          <Button type="primary" size="large" onClick={() => onOpenOrder(draft.confirmedOrderId!)}>
            Xem đơn hàng
          </Button>
        )}
      </div>

      {editing && (
        <DraftDetailsModal
          part={editing}
          draft={draft}
          onClose={() => setEditing(undefined)}
          onSave={(details) => {
            setEditing(undefined)
            onEdit(details)
          }}
        />
      )}
    </>
  )
}
