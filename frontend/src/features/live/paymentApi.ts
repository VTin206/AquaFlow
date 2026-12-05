import { useQuery } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import { useStaff } from '@/features/auth/useStaff'
import { pageParams, type Page, type PageQuery } from '@/shared/api/page'

export type OrderBalance = {
  orderId: number
  orderCode: string
  customerId: number | null
  status: string
  total: number
  received: number
  refunded: number
  paid: number
  due: number
  refundDue: number
}
export type PaymentReceipt = {
  id: number
  orderId: number
  amount: number
  direction: 'IN' | 'OUT'
  method: 'CASH' | 'BANK_TRANSFER'
  reference: string | null
  note: string | null
  recordedBy: number
  recordedByName: string
  createdAt: string
  source: 'SALES' | 'DELIVERY'
}
export type PaymentInput = {
  requestId: string
  amount: number
  direction: 'IN' | 'OUT'
  method: 'CASH' | 'BANK_TRANSFER'
  reference?: string
  note?: string
}
export type CustomerBalance = { customerId: number; name: string; active: boolean; due: number; refundDue: number }
/** Mã thanh toán SePay của đơn. PENDING: đang chờ tiền; PAID: đã thu đủ; UNAVAILABLE: đơn chưa xác nhận/đã hủy hoặc cửa hàng chưa có tài khoản. */
export type PaymentRequest = {
  orderId: number
  status: 'PENDING' | 'PAID' | 'UNAVAILABLE'
  paymentCode: string | null
  amount: number | null
}
export type SepayResult = 'MATCHED' | 'UNMATCHED' | 'UNDERPAID' | 'OVERPAID' | 'WRONG_ACCOUNT' | 'OUTGOING' | 'ORDER_CLOSED'
/** Giao dịch SePay đã nhận; khác MATCHED là chưa ghi vào đơn, nhân viên đối soát thủ công. */
export type SepayTransaction = {
  id: number
  sepayId: number
  gateway: string | null
  transactionDate: string | null
  accountNumber: string | null
  amount: number
  content: string | null
  referenceCode: string | null
  paymentCode: string | null
  orderId: number | null
  orderCode: string | null
  paymentId: number | null
  result: SepayResult
  receivedAt: string
}
export const sepayResultLabels: Record<SepayResult, string> = {
  MATCHED: 'Đã ghi vào đơn',
  UNMATCHED: 'Không có mã đơn',
  UNDERPAID: 'Chuyển thiếu',
  OVERPAID: 'Chuyển thừa',
  WRONG_ACCOUNT: 'Sai tài khoản',
  OUTGOING: 'Tiền ra',
  ORDER_CLOSED: 'Đơn chưa xác nhận/đã hủy',
}
export const paymentApi = {
  /** 200 giao dịch SePay mới nhất. */
  sepayTransactions: () => api.get<SepayTransaction[]>('/sales/sepay-transactions'),
  list: (id: number) => api.get<{ balance: OrderBalance; payments: PaymentReceipt[] }>(`/sales/orders/${id}/payments`),
  create: (id: number, input: PaymentInput) => api.post<PaymentReceipt>(`/sales/orders/${id}/payments`, input),
  /** Hủy phiếu ghi nhầm (chỉ ADMIN); trả số dư mới của đơn. */
  void: (orderId: number, id: number, reason: string) =>
    api.post<OrderBalance>(`/sales/orders/${orderId}/payments/${id}/void`, { reason: reason.trim() }),
  balances: () => api.get<OrderBalance[]>('/sales/order-balances'),
  /** Khách còn phải thu hoặc cần hoàn, nhiều tiền nhất trước. */
  customers: (query: PageQuery) => api.get<Page<CustomerBalance>>('/sales/customer-balances', { params: pageParams(query) }),
  receivables: (id: number) => api.get<OrderBalance[]>(`/sales/customers/${id}/receivables`),
}
export function useOrderPayments(id: number) {
  const staff = useStaff()
  return useQuery({
    queryKey: ['live', 'payments', staff?.name, staff?.role, id],
    queryFn: () => paymentApi.list(id),
    enabled: staff?.role === 'ADMIN' || staff?.role === 'SALES_STAFF',
    refetchInterval: 15000,
  })
}
