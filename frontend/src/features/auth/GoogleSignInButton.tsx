import { useEffect, useRef, useState } from 'react'
import { App, Button } from 'antd'
import { loadGoogleIdentity } from './googleIdentity'
import { useGoogleSettings } from './useGoogleSettings'

type Props = {
  /** Nhận ID token của Google sau khi khách chọn tài khoản. */
  onCredential: (credential: string) => void
  /** Đang đăng nhập: khóa nút để không gửi hai lần. */
  busy?: boolean
}

/**
 * Nút "Đăng nhập bằng Google". Cửa hàng đã cấu hình Client ID thì dùng nút chính thức của Google (bắt buộc để lấy
 * ID token). Nút đó nằm trong iframe, rộng tối đa 400px và không chỉnh được kiểu, nên đặt trong suốt phủ lên nút của
 * trang: người dùng thấy nút cùng kiểu với "Đăng nhập" nhưng bấm vào nút thật của Google.
 * Chưa cấu hình hoặc không tải được thư viện của Google thì hiện nút thường kèm lời giải thích.
 */
export function GoogleSignInButton({ onCredential, busy }: Props) {
  const settings = useGoogleSettings()
  const { message } = App.useApp()
  const container = useRef<HTMLDivElement>(null)
  const latest = useRef(onCredential)
  const [failed, setFailed] = useState(false)
  const [ready, setReady] = useState(false)
  const clientId = settings.data?.enabled ? settings.data.clientId : undefined

  useEffect(() => {
    latest.current = onCredential
  }, [onCredential])

  useEffect(() => {
    if (!clientId) return
    let active = true
    loadGoogleIdentity()
      .then((google) => {
        const parent = container.current
        if (!active || !parent) return
        google.initialize({
          client_id: clientId,
          callback: (response) => latest.current(response.credential),
          ux_mode: 'popup',
          context: 'signin',
        })
        google.renderButton(parent, {
          type: 'standard',
          theme: 'outline',
          size: 'large',
          text: 'signin_with',
          shape: 'rectangular',
          logo_alignment: 'center',
          // Google cho rộng tối đa 400px; CSS phóng phần trong suốt này phủ hết nút hiển thị.
          width: Math.min(400, parent.offsetWidth || 400),
          locale: 'vi',
        })
        setReady(true)
      })
      .catch(() => {
        if (active) setFailed(true)
      })
    return () => {
      active = false
    }
  }, [clientId])

  if (clientId && !failed)
    return (
      <div className="af-google-signin-box">
        <Button size="large" block icon={<GoogleMark />} loading={!ready} disabled={busy} tabIndex={-1} aria-hidden>
          Đăng nhập bằng Google
        </Button>
        <div ref={container} className={`af-google-signin${busy ? ' is-busy' : ''}`} aria-busy={busy} data-testid="google-signin" />
      </div>
    )

  return (
    <Button
      size="large"
      block
      icon={<GoogleMark />}
      loading={settings.isPending}
      onClick={() =>
        message.info(failed ? 'Không tải được Google. Kiểm tra kết nối mạng rồi thử lại.' : 'Cửa hàng chưa bật đăng nhập bằng Google.')
      }
    >
      Đăng nhập bằng Google
    </Button>
  )
}

/** Chữ G nhiều màu theo hướng dẫn nút "Sign in with Google". */
function GoogleMark() {
  return (
    <svg width="18" height="18" viewBox="0 0 48 48" aria-hidden>
      <path
        fill="#EA4335"
        d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"
      />
      <path
        fill="#4285F4"
        d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"
      />
      <path
        fill="#FBBC05"
        d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"
      />
      <path
        fill="#34A853"
        d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"
      />
    </svg>
  )
}
