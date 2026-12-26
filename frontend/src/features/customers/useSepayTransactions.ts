import { useQuery } from '@tanstack/react-query'
import { useStaff } from '@/features/auth/useStaff'
import { paymentApi, type SepayTransaction } from '@/features/live/paymentApi'

/** Giao dịch tiền vào chưa khớp đơn; tiền ra không cần đối soát. */
export const needsReview = (item: SepayTransaction) => item.result !== 'MATCHED' && item.result !== 'OUTGOING'

export function useSepayTransactions() {
  const staff = useStaff()
  return useQuery({
    queryKey: ['live', 'sepay-transactions', staff?.name, staff?.role],
    queryFn: paymentApi.sepayTransactions,
    enabled: staff?.role === 'ADMIN' || staff?.role === 'SALES_STAFF',
    refetchInterval: 30000,
  })
}

/** Số giao dịch chờ đối soát, hiện cạnh tên tab. */
export const useSepayReviewCount = () => (useSepayTransactions().data ?? []).filter(needsReview).length
