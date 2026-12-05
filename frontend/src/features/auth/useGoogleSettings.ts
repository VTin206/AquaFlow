import { useQuery } from '@tanstack/react-query'
import { authService } from './authService'

/** Cấu hình Đăng nhập bằng Google của cửa hàng (bật/tắt và Client ID); ít thay đổi nên chỉ hỏi một lần. */
export const useGoogleSettings = () =>
  useQuery({
    queryKey: ['auth', 'google-settings'],
    queryFn: authService.googleSettings,
    staleTime: Infinity,
    retry: false,
  })
