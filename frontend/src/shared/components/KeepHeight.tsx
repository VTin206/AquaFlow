import { useLayoutEffect, useRef, type ReactNode } from 'react'

/** Giữ chiều cao lớn nhất đã hiện: đổi lựa chọn hay đổi mục trong hộp thoại thì cửa sổ không co lại rồi giãn ra. */
export function KeepHeight({ children }: { children: ReactNode }) {
  const box = useRef<HTMLDivElement>(null)
  const content = useRef<HTMLDivElement>(null)
  useLayoutEffect(() => {
    const outer = box.current
    const inner = content.current
    if (!outer || !inner) return
    let width = 0
    let height = 0
    const keep = () => {
      // Xoay máy hoặc đổi cỡ cửa sổ thì chữ xuống dòng khác đi: đo lại từ đầu.
      if (inner.offsetWidth !== width) height = 0
      width = inner.offsetWidth
      if (inner.offsetHeight <= height) return
      height = inner.offsetHeight
      outer.style.minHeight = `${height}px`
    }
    keep()
    const observer = new ResizeObserver(keep)
    observer.observe(inner)
    return () => observer.disconnect()
  }, [])
  return (
    <div ref={box}>
      <div ref={content} style={{ display: 'flow-root' }}>
        {children}
      </div>
    </div>
  )
}
