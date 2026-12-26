import { useEffect } from 'react'
import { Modal } from 'antd'
import { useBlocker } from 'react-router'

/** Đang có thay đổi chưa lưu thì hỏi lại trước khi sang trang khác; tải lại hoặc đóng tab thì trình duyệt tự hỏi. */
export function LeaveGuard({ when }: { when: boolean }) {
  const blocker = useBlocker(({ currentLocation, nextLocation }) => when && currentLocation.pathname !== nextLocation.pathname)

  useEffect(() => {
    if (!when) return
    const warn = (event: BeforeUnloadEvent) => event.preventDefault()
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [when])

  return (
    <Modal
      open={blocker.state === 'blocked'}
      width={416}
      title="Bỏ thay đổi chưa lưu?"
      okText="Bỏ thay đổi"
      okButtonProps={{ danger: true }}
      cancelText="Ở lại trang"
      onOk={() => blocker.proceed?.()}
      onCancel={() => blocker.reset?.()}
    >
      Những gì bạn vừa sửa sẽ không được lưu.
    </Modal>
  )
}
