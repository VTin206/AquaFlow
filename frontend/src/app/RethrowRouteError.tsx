import { useRouteError } from 'react-router'

/** Lỗi khi hiển thị trang: ném tiếp ra ErrorBoundary của ứng dụng thay vì màn hình lỗi mặc định của router. */
export function RethrowRouteError(): never {
  throw useRouteError()
}
