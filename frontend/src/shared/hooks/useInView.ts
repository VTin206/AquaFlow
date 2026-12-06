import { useEffect, useState } from 'react'

/**
 * Báo khi phần tử lần đầu lọt vào màn hình (dùng cho hiệu ứng hiện ra khi cuộn tới). Đã hiện thì giữ nguyên.
 * Trả về callback ref nên phần tử hiện ra muộn (dữ liệu tải xong mới vẽ) vẫn được theo dõi.
 * Trình duyệt không có IntersectionObserver (hoặc môi trường test) thì coi như đã hiện.
 */
export function useInView<T extends Element>(rootMargin = '0px 0px -10% 0px') {
  const [node, setNode] = useState<T | null>(null)
  const [inView, setInView] = useState(() => typeof IntersectionObserver === 'undefined')
  useEffect(() => {
    if (inView || !node) return
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((entry) => entry.isIntersecting)) {
          setInView(true)
          observer.disconnect()
        }
      },
      { rootMargin },
    )
    observer.observe(node)
    return () => observer.disconnect()
  }, [inView, node, rootMargin])
  return [setNode, inView] as const
}
