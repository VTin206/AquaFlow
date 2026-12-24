import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { Alert, Button, Input, Spin } from 'antd'
import { useNavigate } from 'react-router'
import { messageOrderApi, type ChatMessage, type DraftUpdate, type OrderDraft } from './messageOrderApi'
import { useShopProducts } from './shopService'
import { deliveryWards } from '@/shared/address/hcmWards'
import { ApiError } from '@/shared/api/client'
import './message-order-chat.css'

const localDate = (value: string | null) =>
  value ? new Date(new Date(value).getTime() + 7 * 60 * 60 * 1000).toISOString().slice(0, 16) : ''
const toIso = (value: string) => (value ? `${value}:00+07:00` : null)
const isEditable = (draft: OrderDraft) => draft.status === 'READY' || draft.status === 'NEEDS_INFO'
const statusLabels: Record<OrderDraft['status'], string> = {
  READY: 'Sẵn sàng xác nhận',
  NEEDS_INFO: 'Cần bổ sung',
  CONFIRMED: 'Đã tạo đơn',
  CANCELLED: 'Đã hủy',
  EXPIRED: 'Đã hết hạn',
}

export function MessageOrderChatPage() {
  const [messages, setMessages] = useState<ChatMessage[]>([])
  const [selected, setSelected] = useState<OrderDraft | null>(null)
  const [content, setContent] = useState('')
  const [loading, setLoading] = useState(true)
  const [sending, setSending] = useState(false)
  const [needsRefresh, setNeedsRefresh] = useState(false)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [newProductId, setNewProductId] = useState('')
  const [dirty, setDirty] = useState(false)
  const [formVersion, setFormVersion] = useState(0)
  const bottom = useRef<HTMLDivElement>(null)
  const navigate = useNavigate()
  const catalog = useShopProducts().data ?? []

  const refresh = useCallback((signal?: AbortSignal) => {
    void Promise.all([messageOrderApi.history(), messageOrderApi.drafts()])
      .then(([history, orderDrafts]) => {
        if (signal?.aborted) return
        setError('')
        setNeedsRefresh(false)
        setMessages(history)
        setSelected(orderDrafts.find(isEditable) ?? orderDrafts[0] ?? null)
        setFormVersion((version) => version + 1)
      })
      .catch(() => {
        if (!signal?.aborted) setError('Không tải được cuộc trò chuyện. Vui lòng thử lại.')
      })
      .finally(() => {
        if (!signal?.aborted) setLoading(false)
      })
  }, [])
  useEffect(() => {
    const controller = new AbortController()
    refresh(controller.signal)
    return () => controller.abort()
  }, [refresh])
  useEffect(() => {
    bottom.current?.scrollIntoView?.({ block: 'nearest' })
  }, [messages])

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!content.trim() || sending || saving || dirty || needsRefresh) return
    setSending(true)
    setError('')
    setNotice('Đang phân tích tin nhắn…')
    try {
      setMessages(await messageOrderApi.send(content.trim()))
      setContent('')
      try {
        setSelected((await messageOrderApi.drafts()).find(isEditable) ?? null)
        setFormVersion((version) => version + 1)
      } catch {
        setSelected(null)
        setNeedsRefresh(true)
        setError('Tin nhắn đã gửi. Tải lại để xem bản nháp mới nhất.')
      }
    } catch {
      setSelected(null)
      setNeedsRefresh(true)
      setError('Chưa xác định được tin nhắn đã gửi hay chưa. Tải lại cuộc trò chuyện trước khi gửi lại.')
    } finally {
      setNotice('')
      setSending(false)
    }
  }

  async function saveDraft(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!selected) return
    const form = new FormData(event.currentTarget)
    const update: DraftUpdate = {
      recipientName: String(form.get('recipientName') || ''),
      recipientPhone: String(form.get('recipientPhone') || '').trim() || null,
      deliveryAddress: String(form.get('deliveryAddress') || ''),
      deliveryArea: String(form.get('deliveryArea') || ''),
      requestedDeliveryAt: toIso(String(form.get('requestedDeliveryAt') || '')),
      requestedDeliveryUntil: toIso(String(form.get('requestedDeliveryUntil') || '')),
      note: String(form.get('note') || ''),
      items: selected.items.map((item) => ({
        productId: item.productId,
        quantity: Number(form.get(`qty-${item.productId}`) || item.quantity),
      })),
      stairFloor: Math.min(30, Math.max(0, Math.trunc(Number(form.get('stairFloor') || 0)) || 0)),
    }
    setSaving(true)
    setError('')
    try {
      setSelected(await messageOrderApi.update(selected.id, update))
      setDirty(false)
      setFormVersion((version) => version + 1)
      setNotice('Đã lưu bản nháp.')
    } catch (error) {
      setError(error instanceof ApiError ? error.message : 'Không lưu được bản nháp.')
    } finally {
      setSaving(false)
    }
  }

  async function confirmDraft() {
    if (!selected || dirty || saving || sending) return
    setSaving(true)
    setError('')
    try {
      const result = await messageOrderApi.confirm(selected.id, {
        updatedAt: selected.updatedAt,
        subtotal: selected.subtotal,
        total: selected.total,
      })
      setSelected(result.draft)
      setNotice(
        result.order.status === 'PENDING'
          ? `Đã tạo đơn ${result.order.orderCode}. Cửa hàng sẽ kiểm tra hàng và xác nhận lại với bạn.`
          : `Đã tạo đơn ${result.order.orderCode}.`,
      )
    } catch (error) {
      setError(error instanceof ApiError ? error.message : 'Chưa thể xác nhận đơn nháp.')
    } finally {
      setSaving(false)
    }
  }
  async function cancelDraft() {
    if (!selected) return
    setSaving(true)
    try {
      setSelected(await messageOrderApi.cancel(selected.id))
      setDirty(false)
      setNotice('Đã hủy bản nháp.')
    } catch {
      setError('Không thể hủy bản nháp này.')
    } finally {
      setSaving(false)
    }
  }
  function changeDraftProduct(oldId: number, newId: number) {
    if (!selected) return
    const oldLine = selected.items.find((line) => line.productId === oldId)
    const product = catalog.find((line) => Number(line.id) === newId)
    if (!oldLine || !product) return
    setDirty(true)
    const others = selected.items.filter((line) => line.productId !== oldId)
    const duplicate = others.find((line) => line.productId === newId)
    const next = duplicate
      ? others.map((line) =>
          line.productId === newId
            ? { ...line, quantity: line.quantity + oldLine.quantity, lineTotal: (line.quantity + oldLine.quantity) * line.unitPrice }
            : line,
        )
      : [
          ...others,
          {
            productId: Number(product.id),
            productName: product.name,
            quantity: oldLine.quantity,
            unitPrice: product.price,
            lineTotal: product.price * oldLine.quantity,
          },
        ]
    setSelected({ ...selected, items: next })
  }
  function addDraftProduct() {
    if (!selected || !newProductId) return
    const product = catalog.find((line) => line.id === newProductId)
    if (!product) return
    setDirty(true)
    const exists = selected.items.find((line) => line.productId === Number(product.id))
    setSelected({
      ...selected,
      items: exists
        ? selected.items.map((line) =>
            line.productId === Number(product.id)
              ? { ...line, quantity: line.quantity + 1, lineTotal: (line.quantity + 1) * line.unitPrice }
              : line,
          )
        : [
            ...selected.items,
            { productId: Number(product.id), productName: product.name, quantity: 1, unitPrice: product.price, lineTotal: product.price },
          ],
    })
    setNewProductId('')
  }

  if (loading)
    return (
      <div className="message-chat-loading">
        <Spin size="large" />
        <span>Đang tải cuộc trò chuyện…</span>
      </div>
    )
  return (
    <section className="message-chat-page">
      <header className="message-chat-heading">
        <div>
          <span className="message-chat-eyebrow">ĐẶT HÀNG QUA TIN NHẮN</span>
          <h1>Trợ lý đặt nước AquaFlow</h1>
          <p>Nhắn sản phẩm và số lượng, trợ lý sẽ giúp bạn tạo đơn nháp để kiểm tra.</p>
        </div>
        <Button onClick={() => navigate('/shop')}>Về cửa hàng</Button>
      </header>
      {error && (
        <Alert
          type="error"
          showIcon
          message={error}
          closable={!needsRefresh}
          onClose={() => setError('')}
          action={
            !dirty && (
              <Button size="small" onClick={() => void refresh()}>
                Tải lại
              </Button>
            )
          }
        />
      )}
      {notice && <Alert type="info" showIcon message={notice} closable onClose={() => setNotice('')} />}
      <div className="message-chat-columns">
        <section className="message-chat-panel" aria-label="Tin nhắn">
          <div className="message-chat-panel-title">
            <strong>Cuộc trò chuyện</strong>
          </div>
          <div className="message-chat-history" aria-live="polite">
            {messages.length === 0 && (
              <div className="message-chat-empty">
                <span>👋</span>
                <strong>Xin chào!</strong>
                <p>Bạn có thể nhắn “Cho tôi 2 thùng Aquafina 500ml”, sau đó bổ sung địa chỉ, ngày và giờ giao.</p>
                <p>Để chỉnh đơn, nhắn “Thêm 1 thùng Aquafina 500ml” hoặc “Bỏ Aquafina 500ml”.</p>
              </div>
            )}
            {messages.map((message) => (
              <article key={message.id} className={`message-bubble ${message.direction === 'INBOUND' ? 'from-customer' : 'from-shop'}`}>
                <p>{message.content}</p>
                <time>{new Date(message.createdAt).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })}</time>
              </article>
            ))}
            <div ref={bottom} />
          </div>
          <form className="message-chat-composer" onSubmit={submit}>
            <Input.TextArea
              value={content}
              disabled={sending}
              onChange={(event) => setContent(event.target.value)}
              placeholder="Nhập tin nhắn đặt hàng…"
              autoSize={{ minRows: 1, maxRows: 3 }}
              maxLength={2000}
              aria-label="Nội dung tin nhắn"
            />
            <Button type="primary" htmlType="submit" aria-label="Gửi" loading={sending} disabled={!content.trim() || dirty || saving || needsRefresh}>
              Gửi
            </Button>
          </form>
          {sending && (
            <div className="message-chat-status">
              <Spin size="small" /> Đang phân tích yêu cầu của bạn…
            </div>
          )}
        </section>
        <section className="message-chat-panel message-draft-panel" aria-label="Tóm tắt đơn nháp">
          <div className="message-chat-panel-title">
            <div>
              <strong>Đơn hàng nháp</strong>
              <span>Chỉ tạo đơn chính thức sau khi bạn xác nhận</span>
            </div>
          </div>
          {!selected && (
            <div className="message-chat-empty">
              <span>🧾</span>
              <strong>Chưa có bản nháp</strong>
              <p>Hãy nhắn sản phẩm bạn cần, chúng tôi sẽ lập tóm tắt tại đây.</p>
            </div>
          )}
          {selected && (
            <form key={formVersion} className="message-draft-form" onChange={() => setDirty(true)} onSubmit={saveDraft}>
              <div className="draft-meta">
                <span>Mã nháp #{selected.id}</span>
                <span className={`draft-state ${selected.status.toLowerCase()}`}>{statusLabels[selected.status]}</span>
              </div>
              {selected.confirmedOrderId && (
                <Button onClick={() => navigate(`/shop/orders/${selected.confirmedOrderId}`)}>Xem đơn hàng</Button>
              )}
              {isEditable(selected) && (
                <fieldset className="draft-fields" disabled={sending || saving}>
                  {dirty && <Alert type="info" message="Lưu thay đổi trước khi gửi tin nhắn hoặc xác nhận." />}
                  {selected.productQuestions.length > 0 && <Alert type="warning" showIcon message={selected.productQuestions.join(' ')} />}
                  {selected.missingInformation.length > 0 && (
                    <Alert type="warning" showIcon message="Cần bổ sung thông tin" description={selected.missingInformation.join(' · ')} />
                  )}
                  <div className="draft-items">
                    <strong>Sản phẩm</strong>
                    {selected.items.map((item) => (
                      <div className="draft-item" key={item.productId}>
                        <div>
                          <select
                            aria-label={`Chọn sản phẩm thay cho ${item.productName}`}
                            value={item.productId}
                            onChange={(event) => changeDraftProduct(item.productId, Number(event.target.value))}
                          >
                            {catalog.map((product) => (
                              <option key={product.id} value={product.id}>
                                {product.name}
                              </option>
                            ))}
                          </select>
                          <span>
                            {item.unitPrice.toLocaleString('vi-VN')} ₫ / {item.productName}
                          </span>
                        </div>
                        <Input
                          name={`qty-${item.productId}`}
                          type="number"
                          min={1}
                          max={1000}
                          value={item.quantity}
                          onChange={(event) => {
                            const quantity = Number(event.target.value)
                            if (!Number.isFinite(quantity)) return
                            setSelected({
                              ...selected,
                              items: selected.items.map((line) =>
                                line.productId === item.productId ? { ...line, quantity, lineTotal: line.unitPrice * quantity } : line,
                              ),
                            })
                          }}
                          aria-label={`Số lượng ${item.productName}`}
                        />
                        <Button
                          htmlType="button"
                          type="link"
                          danger
                          onClick={() => {
                            setDirty(true)
                            setSelected({ ...selected, items: selected.items.filter((line) => line.productId !== item.productId) })
                          }}
                        >
                          Xóa
                        </Button>
                      </div>
                    ))}
                    {selected.items.length === 0 && <p>Hãy thêm sản phẩm từ danh mục để tiếp tục.</p>}
                    <div className="draft-add-product">
                      <select aria-label="Thêm sản phẩm" value={newProductId} onChange={(event) => setNewProductId(event.target.value)}>
                        <option value="">Chọn sản phẩm muốn thêm</option>
                        {catalog.map((product) => (
                          <option key={product.id} value={product.id}>
                            {product.name} · {product.price.toLocaleString('vi-VN')} ₫
                          </option>
                        ))}
                      </select>
                      <Button htmlType="button" onClick={addDraftProduct} disabled={!newProductId}>
                        Thêm
                      </Button>
                    </div>
                    <div className="draft-total">
                      <span>Tạm tính sản phẩm</span>
                      <strong>
                        {selected.items.reduce((sum, item) => sum + item.unitPrice * item.quantity, 0).toLocaleString('vi-VN')} ₫
                      </strong>
                    </div>
                    <div className="draft-total">
                      <span>Phí giao</span>
                      <strong>{dirty ? 'Lưu chỉnh sửa để tính lại' : `${selected.deliveryFee.toLocaleString('vi-VN')} ₫`}</strong>
                    </div>
                    {!dirty && (
                      <div className="draft-total">
                        <span>Tổng cộng</span>
                        <strong>{selected.total.toLocaleString('vi-VN')} ₫</strong>
                      </div>
                    )}
                  </div>
                  <label>
                    Tên người nhận
                    <Input name="recipientName" defaultValue={selected.recipientName ?? ''} maxLength={150} />
                  </label>
                  <div className="draft-form-row">
                    <label>
                      Số điện thoại
                      <Input name="recipientPhone" defaultValue={selected.recipientPhone ?? ''} maxLength={13} />
                    </label>
                    <label>
                      Phường / khu vực
                      <select name="deliveryArea" defaultValue={selected.deliveryArea ?? ''}>
                        <option value="">Chọn khu vực giao</option>
                        {deliveryWards.map((ward) => (
                          <option key={ward}>{ward}</option>
                        ))}
                      </select>
                    </label>
                  </div>
                  <label>
                    Địa chỉ giao hàng
                    <Input name="deliveryAddress" defaultValue={selected.deliveryAddress ?? ''} maxLength={1000} />
                  </label>
                  <label>
                    Số tầng đi thang bộ (0 nếu có thang máy hoặc nhà mặt đất)
                    <Input name="stairFloor" type="number" min={0} max={30} defaultValue={selected.stairFloor ?? 0} />
                  </label>
                  <div className="draft-form-row">
                    <label>
                      Giao từ
                      <Input name="requestedDeliveryAt" type="datetime-local" defaultValue={localDate(selected.requestedDeliveryAt)} />
                    </label>
                    <label>
                      Giao đến
                      <Input
                        name="requestedDeliveryUntil"
                        type="datetime-local"
                        defaultValue={localDate(selected.requestedDeliveryUntil)}
                      />
                    </label>
                  </div>
                  <label>
                    Ghi chú
                    <Input name="note" defaultValue={selected.note ?? ''} maxLength={500} />
                  </label>
                  <div className="draft-expiry">Bản nháp hết hạn {new Date(selected.expiresAt).toLocaleString('vi-VN')}</div>
                  <div className="draft-actions">
                    <Button htmlType="submit" loading={saving} disabled={!dirty}>
                      Lưu chỉnh sửa
                    </Button>
                    <Button danger onClick={() => void cancelDraft()} disabled={saving}>
                      Hủy nháp
                    </Button>
                    <Button
                      type="primary"
                      onClick={() => void confirmDraft()}
                      loading={saving}
                      disabled={dirty || selected.status !== 'READY'}
                    >
                      Xác nhận đặt hàng
                    </Button>
                  </div>
                </fieldset>
              )}
            </form>
          )}
        </section>
      </div>
    </section>
  )
}
