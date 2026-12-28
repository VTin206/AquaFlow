import { collectionApi, deliveryApi, type CollectionInput, type DeliveryStop, type ResultInput } from './deliveryApi'
import { deliveryBottleApi, type BottleReturnInput } from './deliveryBottleApi'

export type FinishStopInput = {
  /** Bỏ trống khi điểm giao đã có kết quả, chỉ thu tiếp tiền hoặc vỏ. */
  result?: ResultInput
  bottles?: BottleReturnInput
  collection?: CollectionInput
}
/** Phần đã ghi xong của một điểm giao: gửi lại thì bỏ qua. */
export type StopPart = 'result' | 'bottles' | 'collection'

export type StopValues = ResultInput & {
  amount?: number
  method: 'CASH' | 'BANK_TRANSFER'
  deposit?: number
  bottles?: Record<string, number | undefined>
}
type StopLimits = {
  delivered: boolean
  due: number
  deposit: number
  bottleTypeIds: number[]
  /** Mã yêu cầu cố định theo nội dung, để gửi lại đúng số đã nhập không ghi hai lần. */
  requestId: (payload: string) => string
}

/** Đổi số đã nhập ở một điểm giao thành các phần cần ghi; khoản nào bằng 0 thì bỏ. */
export function stopInput(values: StopValues, { delivered, due, deposit, bottleTypeIds, requestId }: StopLimits): FinishStopInput {
  if (!delivered && values.outcome === 'FAILED') {
    return { result: { outcome: 'FAILED', failureReason: values.failureReason, note: values.note } }
  }
  const returned = bottleTypeIds
    .map((id) => ({ bottleTypeId: id, quantity: values.bottles?.[id] ?? 0 }))
    .filter((line) => line.quantity > 0)
  const money = {
    amount: due > 0 ? (values.amount ?? 0) : 0,
    depositAmount: deposit > 0 ? (values.deposit ?? 0) : 0,
    method: values.method,
    bottlesReturned: 0,
  }
  return {
    result: delivered ? undefined : { outcome: 'SUCCESS', recipientName: values.recipientName, note: values.note },
    bottles: returned.length ? { requestId: requestId(`bottles:${JSON.stringify(returned)}`), lines: returned } : undefined,
    collection: money.amount + money.depositAmount > 0 ? { ...money, requestId: requestId(`money:${JSON.stringify(money)}`) } : undefined,
  }
}

/**
 * Ghi một điểm giao: kết quả → vỏ → tiền. BE chỉ cho thu vỏ và cọc sau khi giao thành công, và tính cọc theo số vỏ đã thu.
 * Mỗi phần là một lần gọi riêng: phần nào đã ghi được thì giữ nguyên, lỗi thì chỉ làm tiếp phần còn lại.
 */
export async function finishStop(
  tripId: number,
  stop: Pick<DeliveryStop, 'id' | 'orderId'>,
  { result, bottles, collection }: FinishStopInput,
  done: Set<StopPart> = new Set(),
) {
  const step = async (part: StopPart, run: () => Promise<unknown>) => {
    if (done.has(part)) return
    await run()
    done.add(part)
  }
  if (result) await step('result', () => deliveryApi.assignmentResult(stop.id, result))
  try {
    if (bottles) await step('bottles', () => deliveryBottleApi.receive(stop.id, bottles))
    if (collection) await step('collection', () => collectionApi.collect(tripId, stop.orderId, collection))
  } catch (error) {
    if (!result) throw error
    throw new Error(`Đã ghi giao thành công nhưng chưa ghi đủ tiền hoặc vỏ: ${(error as Error).message}`, { cause: error })
  }
}
