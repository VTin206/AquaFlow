import { useCallback, useEffect, useRef, useState } from 'react'
import { ApiError } from '@/shared/api/client'
import { toDraftUpdate } from './chatDraft'
import { messageOrderApi, type OrderDraft } from './messageOrderApi'

/** Bấm + − liên tiếp chỉ gửi một lần lưu. */
const SAVE_DELAY = 600

/**
 * Đơn nháp đang xem, sửa tới đâu tự lưu tới đó.
 * Mỗi lúc chỉ một lần lưu chạy; sửa thêm trong lúc lưu thì lưu tiếp bản mới nhất. Lưu hỏng thì trở về bản đã lưu gần nhất.
 */
export function useChatDraft(onError: (message: string) => void) {
  const [draft, setDraft] = useState<OrderDraft | null>(null)
  const [unsaved, setUnsaved] = useState(false)
  const latest = useRef<OrderDraft | null>(null)
  const saved = useRef<OrderDraft | null>(null)
  const dirty = useRef(false)
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined)
  const running = useRef<Promise<OrderDraft | null> | null>(null)
  // Tăng mỗi khi nháp được thay từ bên ngoài, để kết quả lưu về trễ không đè lên bản mới.
  const version = useRef(0)

  const put = useCallback((next: OrderDraft | null) => {
    latest.current = next
    dirty.current = false
    setDraft(next)
    setUnsaved(false)
  }, [])

  /** Thay bằng bản backend vừa trả về. */
  const show = useCallback(
    (next: OrderDraft | null) => {
      clearTimeout(timer.current)
      version.current += 1
      saved.current = next
      put(next)
    },
    [put],
  )

  /** Lưu hết phần đang sửa rồi trả về bản đã lưu; lưu hỏng thì trả về null. */
  const flush = useCallback((): Promise<OrderDraft | null> => {
    clearTimeout(timer.current)
    if (running.current) return running.current
    if (!dirty.current) return Promise.resolve(saved.current)
    const started = version.current
    const run = async () => {
      try {
        while (dirty.current && latest.current && version.current === started) {
          const sending = latest.current
          dirty.current = false
          const result = await messageOrderApi.update(sending.id, toDraftUpdate(sending))
          if (version.current !== started) break
          // Lưu nháp làm backend quên câu hỏi về sản phẩm chưa rõ; giữ lại trên màn hình để khách không bỏ sót món đó.
          saved.current = {
            ...result,
            productQuestions: result.productQuestions.length ? result.productQuestions : sending.productQuestions,
          }
          if (!dirty.current) put(saved.current)
        }
        return saved.current
      } catch (error) {
        if (version.current === started) {
          put(saved.current)
          onError(error instanceof ApiError ? error.message : 'Không lưu được thay đổi. Vui lòng thử lại.')
        }
        return null
      } finally {
        running.current = null
      }
    }
    running.current = run()
    return running.current
  }, [onError, put])

  /** Sửa nháp trên màn hình ngay. `soon`: gom nhiều lần bấm rồi mới lưu. */
  const edit = useCallback(
    (patch: Partial<OrderDraft>, soon = false) => {
      if (!latest.current) return Promise.resolve(null)
      latest.current = { ...latest.current, ...patch }
      dirty.current = true
      setDraft(latest.current)
      setUnsaved(true)
      if (!soon) return flush()
      clearTimeout(timer.current)
      timer.current = setTimeout(() => void flush(), SAVE_DELAY)
      return Promise.resolve(latest.current)
    },
    [flush],
  )

  // Rời trang khi còn phần chưa lưu thì gửi nốt.
  useEffect(() => () => void flush(), [flush])

  return { draft, unsaved, show, edit, flush }
}
