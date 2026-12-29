import { useQuery } from '@tanstack/react-query'
import { useAuth } from '@/features/auth/useAuth'
import { useStaff } from '@/features/auth/useStaff'
import { collectionApi, deliveryApi, RECENT_TRIP_DAYS } from './deliveryApi'

const useWho = () => {
  const { user } = useAuth()
  const staff = useStaff()
  return [user?.email, staff?.role] as const
}

/**
 * Dữ liệu giao hàng của tài khoản thật; cùng khóa nên các màn hình dùng chung một bản và cùng được làm mới.
 * Chuyến chưa xong và chuyến có hoạt động trong 30 ngày; chuyến cũ hơn xem từ chi tiết đơn.
 */
export function useLiveTrips(enabled = true) {
  const who = useWho()
  return useQuery({
    queryKey: ['live', 'delivery-trips', ...who],
    queryFn: () => deliveryApi.list({ days: RECENT_TRIP_DAYS }),
    enabled,
    refetchInterval: 15000,
  })
}

export function useLiveTrip(id: number) {
  const who = useWho()
  return useQuery({ queryKey: ['live', 'delivery-trip', ...who, id], queryFn: () => deliveryApi.detail(id), refetchInterval: 15000 })
}

export function useTripCollections(id: number) {
  const who = useWho()
  return useQuery({ queryKey: ['live', 'delivery-collections', ...who, id], queryFn: () => collectionApi.get(id), refetchInterval: 15000 })
}

export function useAvailableOrders(enabled = true) {
  const who = useWho()
  return useQuery({ queryKey: ['live', 'delivery-available', ...who], queryFn: deliveryApi.available, refetchInterval: 15000, enabled })
}

/** Nhân viên và xe đổi rảnh/bận theo thao tác của người khác: mở form là tải lại, để không chọn nhầm người vừa bận. */
const availability = { refetchInterval: 15000, refetchOnMount: 'always' } as const

export function useDeliveryDrivers(enabled = true) {
  const who = useWho()
  return useQuery({ queryKey: ['live', 'delivery-drivers', ...who], queryFn: deliveryApi.drivers, enabled, ...availability })
}

/** Danh mục xe, kèm chuyến đang giữ từng xe. */
export function useVehicles(enabled = true) {
  const who = useWho()
  return useQuery({ queryKey: ['live', 'delivery-vehicles', ...who], queryFn: deliveryApi.vehicles, enabled, ...availability })
}
