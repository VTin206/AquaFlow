import type { QueryClient } from '@tanstack/react-query'
import { customerKeys } from '@/features/customers/useCustomers'
import { invalidateLiveData } from '@/features/live/invalidateLiveData'
import { runEach } from '@/shared/utils/bulk'
import type { WaitingOrder } from './components/WaitingOrdersCard'
import {
  deliveryApi,
  type AvailableOrder,
  type DeliveryAttempt,
  type DeliveryDriver,
  type Vehicle,
  type DeliveryStop,
  type DeliveryTrip,
  type ResultInput,
  type SettlementInput,
  type TripCollections,
} from './deliveryApi'
import { finishStop, type FinishStopInput } from './finishStop'
import { finishTrip, type FinishTripInput } from './finishTrip'
import { useAvailableOrders, useDeliveryDrivers, useLiveTrip, useLiveTrips, useTripCollections, useVehicles } from './useLiveTrips'

type Q<T> = { data?: T; isPending: boolean; isError: boolean; error: Error | null; refetch: () => unknown }
export type CreateResult = { tripId: number; failed: { item: WaitingOrder; error: string }[] }

export type TripOps = {
  create: (values: { driverId?: number; vehicleId?: number }, orders: WaitingOrder[]) => Promise<CreateResult>
  dispatchAll: (trip: DeliveryTrip) => Promise<unknown>
  dispatchStop: (trip: DeliveryTrip, stop: DeliveryStop) => Promise<unknown>
  /** Xuất kho các đơn còn lại rồi khởi hành; đơn nào không xuất được thì dừng, chuyến chưa chạy. */
  dispatchAndDepart: (trip: DeliveryTrip) => Promise<unknown>
  depart: (trip: DeliveryTrip) => Promise<unknown>
  cancel: (trip: DeliveryTrip) => Promise<unknown>
  removeStop: (trip: DeliveryTrip, stop: DeliveryStop) => Promise<unknown>
  addOrder: (trip: DeliveryTrip, order: AvailableOrder) => Promise<unknown>
  /** Khách không nhận lại đơn giao thất bại: thôi chờ xếp chuyến. */
  declineRedelivery: (orderId: string) => Promise<unknown>
  settle: (trip: DeliveryTrip, input: SettlementInput) => Promise<unknown>
  attempts: (stop: DeliveryStop) => Promise<DeliveryAttempt[]>
  assignDriver: (trip: DeliveryTrip, driverId: number) => Promise<unknown>
  recordResult: (stop: DeliveryStop, input: ResultInput) => Promise<unknown>
  finishStop: (trip: DeliveryTrip, stop: DeliveryStop, input: FinishStopInput) => Promise<unknown>
  /** Ghi mọi đơn còn mở rồi đối soát khi tài xế về. */
  finishTrip: (trip: DeliveryTrip, input: FinishTripInput) => Promise<unknown>
  refresh: (client: QueryClient) => Promise<unknown>
}

/** Nguồn dữ liệu và thao tác của màn hình chuyến giao. */
export type TripBackend = {
  useTrips: () => Q<DeliveryTrip[]>
  useDetail: (id: number) => Q<DeliveryTrip>
  useCollections: (id: number) => Q<TripCollections>
  useDrivers: (enabled?: boolean) => Q<DeliveryDriver[]>
  useVehicles: (enabled?: boolean) => Q<Vehicle[]>
  useAvailable: () => Q<AvailableOrder[]>
  ops: TripOps
}

const liveTripBackend: TripBackend = {
  useTrips: useLiveTrips,
  useDetail: useLiveTrip,
  useCollections: useTripCollections,
  useDrivers: useDeliveryDrivers,
  useVehicles,
  useAvailable: useAvailableOrders,
  ops: {
    create: async (values, orders) => {
      const trip = await deliveryApi.create({ driverId: values.driverId, vehicleId: values.vehicleId })
      const result = await runEach(orders, (order) => deliveryApi.add(trip.id, Number(order.id), order.redelivery))
      return { tripId: trip.id, failed: result.failed }
    },
    dispatchAll: (trip) => deliveryApi.dispatch(trip.id),
    dispatchStop: (_, stop) => deliveryApi.dispatchAssignment(stop.id),
    dispatchAndDepart: async (trip) => {
      const ready = await deliveryApi.dispatch(trip.id)
      if (ready.orders.some((stop) => stop.orderStatus !== 'OUT_FOR_DELIVERY')) {
        throw new Error('Có đơn chưa xuất kho được nên chuyến chưa khởi hành.')
      }
      return deliveryApi.depart(trip.id)
    },
    depart: (trip) => deliveryApi.depart(trip.id),
    cancel: (trip) => deliveryApi.cancel(trip.id),
    removeStop: (trip, stop) => deliveryApi.remove(trip.id, stop.orderId),
    addOrder: (trip, order) => deliveryApi.add(trip.id, order.id, order.redeliveryEligible),
    declineRedelivery: (orderId) => deliveryApi.declineRedelivery(Number(orderId)),
    settle: (trip, input) => deliveryApi.settle(trip.id, input),
    attempts: (stop) => deliveryApi.assignmentAttempts(stop.id),
    assignDriver: (trip, driverId) => deliveryApi.assign(trip.id, driverId),
    recordResult: (stop, input) => deliveryApi.assignmentResult(stop.id, input),
    finishStop: (trip, stop, input) => finishStop(trip.id, stop, input),
    finishTrip: (trip, input) => finishTrip(trip.id, input),
    refresh: (client) => Promise.all([invalidateLiveData(client), client.invalidateQueries({ queryKey: customerKeys.all })]),
  },
}

/** Số đơn của một điểm giao, dùng để tìm đơn trong danh sách đơn. */
export const stopOrderId = (stop: Pick<DeliveryStop, 'orderId'>) => String(stop.orderId)

export const useTripBackend = () => liveTripBackend
