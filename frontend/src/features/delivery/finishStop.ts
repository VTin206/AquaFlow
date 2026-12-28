import { collectionApi, deliveryApi, type CollectionInput, type DeliveryStop, type ResultInput } from './deliveryApi'
import { deliveryBottleApi, type BottleReturnInput } from './deliveryBottleApi'

export type FinishStopInput = {
  /** Bỏ trống khi điểm giao đã có kết quả, chỉ thu tiếp tiền hoặc vỏ. */
  result?: ResultInput
  bottles?: BottleReturnInput
  collection?: CollectionInput
}

/**
 * Ghi một điểm giao: kết quả → vỏ → tiền. BE chỉ cho thu vỏ và cọc sau khi giao thành công, và tính cọc theo số vỏ đã thu.
 * Mỗi phần là một lần gọi riêng: phần nào đã ghi được thì giữ nguyên, lỗi thì chỉ làm tiếp phần còn lại.
 */
export async function finishStop(tripId: number, stop: Pick<DeliveryStop, 'id' | 'orderId'>, input: FinishStopInput) {
  if (input.result) await deliveryApi.assignmentResult(stop.id, input.result)
  if (!input.bottles && !input.collection) return
  try {
    if (input.bottles) await deliveryBottleApi.receive(stop.id, input.bottles)
    if (input.collection) await collectionApi.collect(tripId, stop.orderId, input.collection)
  } catch (error) {
    if (!input.result) throw error
    throw new Error(`Đã ghi giao thành công nhưng chưa ghi đủ tiền hoặc vỏ: ${(error as Error).message}`, { cause: error })
  }
}
