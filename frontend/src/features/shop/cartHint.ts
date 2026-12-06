import { currency } from '@/shared/utils/format'
import type { ShellDeposit } from './components/CheckoutDeposit'

/**
 * Câu nhắc dưới tiền hàng tạm tính của giỏ.
 * - Giỏ không có bình đổi vỏ: chỉ nhắc chưa gồm phí giao, không nhắc cọc vỏ.
 * - Có bình đổi vỏ và biết giá cọc: nói rõ số tiền cọc dự kiến nếu khách chưa có vỏ để đổi.
 * - Có bình nhưng chưa biết giá cọc (đang tải, lỗi, thiếu giá): không ghi số có thể sai, báo cửa hàng sẽ báo cọc.
 */
export function cartHint(deposit: Pick<ShellDeposit, 'count' | 'status' | 'amount'>): string {
  const base = 'Chưa gồm phí giao.'
  if (deposit.status === 'none') return base
  if (deposit.status === 'ready' && (deposit.amount ?? 0) > 0) {
    // Khoảng trắng không ngắt dòng để số tiền và ký hiệu ₫ luôn đi liền nhau.
    const money = currency(deposit.amount ?? 0).replace(' ', ' ')
    return `${base} Nếu chưa có vỏ để đổi, cọc vỏ dự kiến ${money} (${deposit.count} vỏ).`
  }
  if (deposit.status === 'ready') return base
  return `${base} Nếu chưa có vỏ để đổi, cửa hàng sẽ báo tiền cọc vỏ.`
}
