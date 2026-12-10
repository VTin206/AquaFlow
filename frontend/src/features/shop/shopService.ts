import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useAuth } from '@/features/auth/useAuth'
import { isCustomer } from '@/features/auth/accountAccess'
import { customerOrderApi } from './customerOrderApi'
import { catalogApi, type CatalogProduct } from '@/features/live/catalogApi'
import { guestOrderApi, type GuestOrderInput } from '@/features/live/guestOrderApi'
import type { PaymentMethod } from '@/features/live/orderApi'
import { orderTrackingApi, type TrackedOrderSummary } from '@/features/live/orderTrackingApi'
import { catalogFromApi } from '@/features/inventory/catalogGroups'
import type { Product } from '@/features/inventory/types'
import { resolveProductImage } from '@/features/inventory/productImages'
import type { PublicOrder } from '@/features/orders/types'
import { settingsApi } from '@/features/settings/settingsApi'
import { useSettings } from '@/features/settings/settingsService'
import type { StoreSettings } from '@/features/settings/types'

// Kênh công khai cho khách; live checkout gửi đơn qua guest order API.

/** Thông tin sản phẩm khách được xem: không lộ số tồn hay giá vốn. */
export type ShopProduct = Pick<Product, 'id' | 'name' | 'brand' | 'unit' | 'price' | 'image' | 'catalog'> & {
  sku: string
  available: boolean | null
  unitsPerCase?: number | null
  bottleTypeName?: string | null
  bottleTypeId?: number | null
}

export type ShopContact = Partial<
  Pick<StoreSettings, 'storeName' | 'phone' | 'address' | 'email' | 'openingHours' | 'bankName' | 'bankAccount' | 'bankHolder'>
>
export type TransferAccount = Pick<StoreSettings, 'bankName' | 'bankAccount' | 'bankHolder'>

/**
 * Mã sản phẩm "Bán chạy" theo thứ hạng. Chỉ để sắp xếp và gắn nhãn: lỗi thì coi như không có,
 * trang vẫn hiện đủ sản phẩm theo thứ tự thường.
 */
export const useBestSellerIds = (): string[] =>
  useQuery({
    queryKey: [...shopKeys.products, 'best-sellers'],
    queryFn: () => catalogApi.bestSellers().then((ids) => ids.map(String)),
    staleTime: 5 * 60_000,
    retry: false,
  }).data ?? []

/** Thông tin liên hệ cửa hàng hiện trên trang khách. */
export const useShopContact = (): ShopContact | undefined =>
  useQuery({ queryKey: ['live', 'store-profile'], queryFn: settingsApi.profile, staleTime: 60_000 }).data

/**
 * Tài khoản nhận chuyển khoản cho trang khách: lấy từ hồ sơ công khai của cửa hàng, nhân viên thì từ cài đặt.
 * Chưa có số tài khoản thì trả undefined để trang báo "Chưa hỗ trợ" thay vì hiện mã QR sai.
 */
export function useTransferAccount(): TransferAccount | undefined {
  const contact = useShopContact()
  const { data: settings } = useSettings()
  const source = settings?.bankAccount ? settings : contact
  return source?.bankAccount ? { bankName: source.bankName, bankAccount: source.bankAccount, bankHolder: source.bankHolder } : undefined
}

export const toShopProduct = (product: CatalogProduct): ShopProduct => ({
  id: String(product.id),
  sku: product.sku,
  name: product.name,
  brand: product.brand ?? '',
  unit: product.unit,
  price: product.salePrice,
  available: product.active ? null : false,
  unitsPerCase: product.unitsPerCase,
  bottleTypeName: product.bottleTypeName,
  bottleTypeId: product.bottleTypeId,
  image: resolveProductImage(product),
  catalog: catalogFromApi(product),
})

export const shopKeys = { products: ['shop', 'products'] as const, track: (token: string) => ['shop', 'track', token] as const }

export const useShopProducts = () =>
  useQuery<ShopProduct[]>({
    queryKey: [...shopKeys.products, 'live'],
    queryFn: () => catalogApi.products().then((products) => products.map(toShopProduct)),
  })

export type WebOrderDraft = {
  customer: string
  phone: string
  address: string
  area: string
  floor?: number
  expectedTotal?: number
  appointment?: string
  /** Cuối khung giờ khách chọn. */
  appointmentUntil?: string
  note?: string
  paymentMethod?: PaymentMethod
  lines: { productId: string; quantity: number }[]
}

export const toGuestOrderInput = (draft: WebOrderDraft): GuestOrderInput => ({
  recipientName: draft.customer,
  recipientPhone: draft.phone,
  deliveryAddress: draft.address,
  deliveryArea: draft.area,
  ...(draft.floor !== undefined ? { stairFloor: draft.floor } : {}),
  ...(draft.expectedTotal !== undefined ? { expectedTotal: draft.expectedTotal } : {}),
  items: draft.lines.map((line) => ({ productId: Number(line.productId), quantity: line.quantity })),
  ...(draft.appointment ? { requestedDeliveryAt: draft.appointment } : {}),
  ...(draft.appointment && draft.appointmentUntil ? { requestedDeliveryUntil: draft.appointmentUntil } : {}),
  ...(draft.note ? { note: draft.note } : {}),
  ...(draft.paymentMethod ? { paymentMethod: draft.paymentMethod } : {}),
})

export function useShopProduct(id: string) {
  return useQuery<ShopProduct>({
    queryKey: ['shop', 'product', 'live', id],
    queryFn: async () => toShopProduct(await catalogApi.product(id)),
    retry: false,
  })
}

export function usePlaceWebOrder() {
  const { user } = useAuth()
  const queryClient = useQueryClient()
  return useMutation<Awaited<ReturnType<typeof guestOrderApi.create>>, Error, WebOrderDraft>({
    mutationFn: (draft) => {
      if (isCustomer(user)) return customerOrderApi.create(toGuestOrderInput(draft))
      return guestOrderApi.create(toGuestOrderInput(draft))
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['live', 'orders-view'] })
      queryClient.invalidateQueries({ queryKey: ['live', 'customer-orders'] })
    },
  })
}

/** Theo dõi đơn qua liên kết riêng; tự cập nhật mỗi 20 giây. */
export function useTrackedOrder(token: string) {
  return useQuery<PublicOrder>({
    queryKey: [...shopKeys.track(token), 'live'],
    queryFn: () => orderTrackingApi.byToken(token),
    retry: false,
    refetchInterval: 20_000,
  })
}

/** Mã thanh toán SePay của đơn tra bằng liên kết; hỏi lại vài giây một lần để thấy đã thanh toán. */
export function useTrackedPaymentRequest(token: string, enabled: boolean) {
  return useQuery({
    queryKey: [...shopKeys.track(token), 'payment-request'],
    queryFn: () => orderTrackingApi.paymentRequest(token),
    enabled,
    retry: false,
    refetchInterval: 5000,
  })
}

/** Tra cứu chỉ bằng số điện thoại đặt hàng: trả trạng thái các đơn gần nhất, mã đơn đã che. */
export function useLookupOrdersByPhone() {
  return (phone: string): Promise<TrackedOrderSummary[]> => orderTrackingApi.lookupByPhone(phone)
}

/** Mã đơn + số điện thoại: trả đơn đầy đủ kèm liên kết riêng để mở trang theo dõi. */
export function useLookupOrderByCode() {
  return (orderCode: string, phone: string): Promise<PublicOrder> => orderTrackingApi.lookup(orderCode, phone)
}
