import { useCallback, useEffect, useRef, useState } from 'react'
import { Alert, Button, Drawer, Input, Spin } from 'antd'
import type { TextAreaRef } from 'antd/es/input/TextArea'
import { ChevronUp, MessageCircle, SendHorizontal } from 'lucide-react'
import { useNavigate } from 'react-router'
import { ApiError } from '@/shared/api/client'
import { currency } from '@/shared/utils/format'
import { composerHint, isEditable } from './chatDraft'
import { ChatDraftPanel } from './components/ChatDraftPanel'
import { ChatSuggestions } from './components/ChatSuggestions'
import { ShopReply } from './components/ShopReply'
import { messageOrderApi, type ChatMessage, type OrderDraft } from './messageOrderApi'
import { useBestSellerIds, useShopProducts } from './shopService'
import { useChatDraft } from './useChatDraft'
import { useNarrow } from './useNarrow'
import './message-order-chat.css'

const clock = (iso: string) => new Date(iso).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })
const NO_PRODUCTS: never[] = []

export function MessageOrderChatPage() {
  const [messages, setMessages] = useState<ChatMessage[]>([])
  const [content, setContent] = useState('')
  /** Tin vừa gửi, hiện ngay trong khung chat khi chưa có phản hồi. */
  const [pending, setPending] = useState('')
  const [loading, setLoading] = useState(true)
  const [needsRefresh, setNeedsRefresh] = useState(false)
  const [action, setAction] = useState<'confirm' | 'cancel'>()
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [draftOpen, setDraftOpen] = useState(false)
  const history = useRef<HTMLDivElement>(null)
  const composer = useRef<TextAreaRef>(null)
  const navigate = useNavigate()
  const narrow = useNarrow(850)
  const catalog = useShopProducts().data ?? NO_PRODUCTS
  const bestSellers = useBestSellerIds()
  const { draft, unsaved, show, edit, flush } = useChatDraft(setError)

  const refresh = useCallback(
    (signal?: AbortSignal) => {
      void Promise.all([messageOrderApi.history(), messageOrderApi.drafts()])
        .then(([nextMessages, drafts]) => {
          if (signal?.aborted) return
          setError('')
          setNeedsRefresh(false)
          setMessages(nextMessages)
          show(drafts.find(isEditable) ?? drafts[0] ?? null)
        })
        .catch(() => {
          if (!signal?.aborted) setError('Không tải được cuộc trò chuyện. Vui lòng thử lại.')
        })
        .finally(() => {
          if (!signal?.aborted) setLoading(false)
        })
    },
    [show],
  )
  useEffect(() => {
    const controller = new AbortController()
    refresh(controller.signal)
    return () => controller.abort()
  }, [refresh])
  // Chỉ cuộn bên trong khung chat, không kéo cả trang.
  const scrollToEnd = useCallback(() => {
    if (history.current) history.current.scrollTop = history.current.scrollHeight
  }, [])
  useEffect(scrollToEnd, [messages, pending, loading, scrollToEnd])

  const busy = Boolean(pending || action)
  const hint = busy || needsRefresh ? 'Nhập tin nhắn…' : composerHint(draft)

  async function send() {
    const text = content.trim()
    if (!text || busy || needsRefresh) return
    setPending(text)
    setContent('')
    setError('')
    setNotice('')
    // Lưu phần đang sửa trước, để trợ lý đọc đúng đơn khách đang thấy.
    if (unsaved && !(await flush())) {
      setPending('')
      setContent(text)
      return
    }
    try {
      setMessages(await messageOrderApi.send(text))
      try {
        show((await messageOrderApi.drafts()).find(isEditable) ?? null)
      } catch {
        show(null)
        setNeedsRefresh(true)
        setError('Tin nhắn đã gửi. Tải lại để xem đơn nháp mới nhất.')
      }
    } catch {
      show(null)
      setNeedsRefresh(true)
      setContent(text)
      setError('Chưa xác định được tin nhắn đã gửi hay chưa. Tải lại cuộc trò chuyện trước khi gửi lại.')
    } finally {
      setPending('')
      composer.current?.focus({ preventScroll: true })
    }
  }

  const editDraft = (patch: Partial<OrderDraft>, soon?: boolean) => {
    setError('')
    setNotice('')
    void edit(patch, soon)
  }

  async function confirmDraft() {
    if (!draft || busy || unsaved) return
    setAction('confirm')
    setError('')
    try {
      const { draft: confirmed, order } = await messageOrderApi.confirm(draft.id, {
        updatedAt: draft.updatedAt,
        subtotal: draft.subtotal,
        total: draft.total,
      })
      show(confirmed)
      setNotice(
        order.status === 'PENDING'
          ? `Đã tạo đơn ${order.orderCode}. Cửa hàng sẽ kiểm tra hàng và xác nhận lại với bạn.`
          : `Đã tạo đơn ${order.orderCode}.`,
      )
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'Chưa đặt được hàng. Vui lòng thử lại.')
    } finally {
      setAction(undefined)
    }
  }

  async function cancelDraft() {
    if (!draft || busy) return
    setAction('cancel')
    setError('')
    try {
      // Đợi lần lưu đang chạy xong, tránh hai yêu cầu cùng sửa một nháp.
      if (unsaved) await flush()
      show(await messageOrderApi.cancel(draft.id))
      setNotice('Đã hủy đơn nháp.')
    } catch {
      setError('Không thể hủy đơn nháp này.')
    } finally {
      setAction(undefined)
    }
  }

  if (loading)
    return (
      <div className="chat-loading">
        <Spin size="large" />
        <span>Đang tải cuộc trò chuyện…</span>
      </div>
    )

  // Câu mẫu lấy từ hàng đang bán, bán chạy trước, để khách bấm là đặt được ngay.
  const onSale = catalog.filter((product) => product.available !== false)
  const popular = bestSellers.flatMap((id) => onSale.find((product) => product.id === id) ?? [])
  const samples = [
    ...[...new Set([...popular, ...onSale])].slice(0, 2).map((product) => `Cho tôi 2 ${product.unit.toLowerCase()} ${product.name}`),
    'Cửa hàng có những loại nước nào?',
  ]

  const alerts = (
    <>
      {error && (
        <Alert
          type="error"
          showIcon
          title={error}
          closable={needsRefresh ? false : { onClose: () => setError('') }}
          action={
            !unsaved && (
              <Button size="small" onClick={() => refresh()}>
                Tải lại
              </Button>
            )
          }
        />
      )}
      {notice && <Alert type="success" showIcon title={notice} closable={{ onClose: () => setNotice('') }} />}
    </>
  )
  const panel = (
    <ChatDraftPanel
      draft={draft}
      catalog={catalog}
      unsaved={unsaved}
      busy={busy}
      confirming={action === 'confirm'}
      onEdit={editDraft}
      onConfirm={() => void confirmDraft()}
      onCancel={() => void cancelDraft()}
      onOpenOrder={(id) => navigate(`/shop/orders/${id}`)}
    />
  )
  const units = draft?.items.reduce((sum, item) => sum + item.quantity, 0) ?? 0

  return (
    <section className="chat-page">
      <h1>Đặt hàng qua chat</h1>
      {!(narrow && draftOpen) && alerts}
      <div className="chat-frame">
        <section className="chat-talk" aria-label="Tin nhắn">
          <div ref={history} className="chat-history" aria-live="polite">
            {messages.length === 0 && !pending && (
              <div className="chat-empty">
                <MessageCircle size={34} strokeWidth={1.5} aria-hidden />
                <p>Bạn cần đặt nước gì?</p>
                <div className="chat-suggestions">
                  {samples.map((sample) => (
                    <Button
                      key={sample}
                      onClick={() => {
                        setContent(sample)
                        composer.current?.focus({ preventScroll: true })
                      }}
                    >
                      <span>{sample}</span>
                    </Button>
                  ))}
                </div>
              </div>
            )}
            {messages.map((message) => (
              <article key={message.id} className={`chat-bubble ${message.direction === 'INBOUND' ? 'from-customer' : 'from-shop'}`}>
                {message.direction === 'INBOUND' ? <p>{message.content}</p> : <ShopReply content={message.content} />}
                <time>{clock(message.createdAt)}</time>
              </article>
            ))}
            {pending && (
              <>
                <article className="chat-bubble from-customer">
                  <p>{pending}</p>
                </article>
                <div className="chat-bubble from-shop chat-typing" role="status" aria-label="Đang trả lời">
                  <i />
                  <i />
                  <i />
                </div>
              </>
            )}
            {draft && !busy && !needsRefresh && <ChatSuggestions draft={draft} onPick={(patch) => editDraft(patch)} onShow={scrollToEnd} />}
          </div>
          <form
            className="chat-composer"
            onSubmit={(event) => {
              event.preventDefault()
              void send()
            }}
          >
            <Input.TextArea
              ref={composer}
              value={content}
              onChange={(event) => setContent(event.target.value)}
              onPressEnter={(event) => {
                // Shift+Enter xuống dòng; đang gõ dở bằng bộ gõ thì Enter là chốt chữ, không gửi.
                if (event.shiftKey || event.nativeEvent.isComposing) return
                event.preventDefault()
                void send()
              }}
              placeholder={hint}
              // antd chỉ đo lại chiều cao khi value hoặc số dòng đổi; thêm phần lẻ theo hint để cú pháp dài không bị cắt.
              autoSize={{ minRows: 1, maxRows: 4 + hint.length / 1000 }}
              maxLength={2000}
              enterKeyHint="send"
              aria-label="Nội dung tin nhắn"
            />
            <Button
              type="primary"
              htmlType="submit"
              aria-label="Gửi"
              icon={<SendHorizontal size={18} />}
              disabled={!content.trim() || busy || needsRefresh}
            />
          </form>
          {narrow && draft && (
            <button type="button" className="chat-draft-bar" onClick={() => setDraftOpen(true)}>
              <span>
                Đơn nháp · {units} sản phẩm
                {draft.status === 'NEEDS_INFO' && <em>Cần bổ sung</em>}
              </span>
              <strong>{unsaved ? 'Đang tính…' : currency(draft.total)}</strong>
              <ChevronUp size={18} aria-hidden />
            </button>
          )}
        </section>
        {!narrow && (
          <section className="chat-draft" aria-label="Đơn nháp">
            {panel}
          </section>
        )}
      </div>
      {narrow && (
        <Drawer
          open={draftOpen}
          onClose={() => setDraftOpen(false)}
          placement="bottom"
          size="85dvh"
          title="Đơn nháp"
          closable={{ placement: 'end' }}
          styles={{ body: { padding: 0 } }}
        >
          <div className="chat-draft">
            {alerts}
            {panel}
          </div>
        </Drawer>
      )}
    </section>
  )
}
