import { collectionApi, deliveryApi, type DeliveryStop, type SettlementInput, type TripCollections } from './deliveryApi'
import { finishStop, type FinishStopInput, type StopPart } from './finishStop'

export type HandoverTotals = { cash: number; bottles: number; deposit: number }
/** Phần đã ghi xong của từng điểm giao, giữ qua các lần bấm lại. */
export type TripProgress = Record<number, StopPart[]>
export type FinishTripInput = {
  stops: { stop: Pick<DeliveryStop, 'id' | 'orderId' | 'orderCode'>; input: FinishStopInput }[]
  /** Số phải nộp đang hiện trên màn hình lúc bấm; BE tính ra số khác thì không đối soát. */
  expected: HandoverTotals
  received: HandoverTotals
  note?: string
  /** Phiếu thu đã có lúc mở cửa sổ; phiếu mới hơn của cùng đơn là phiếu do lần bấm trước ghi. */
  knownReceipts: number[]
  progress: TripProgress
}

/** Có đơn chưa ghi được: chuyến chưa đối soát, các phần đã ghi nằm trong `progress`. */
export class FinishTripError extends Error {
  readonly progress: TripProgress
  readonly failed: Record<number, string>
  constructor(message: string, progress: TripProgress, failed: Record<number, string> = {}) {
    super(message)
    this.progress = progress
    this.failed = failed
  }
}

/** Số phải nộp: phần BE đã ghi cộng phần đang nhập nhưng chưa ghi. Chuyển khoản không nằm trong tiền tài xế cầm về. */
export function handoverTotals(collections: TripCollections, stops: FinishTripInput['stops'], progress: TripProgress): HandoverTotals {
  const totals = { cash: collections.cashExpected, bottles: collections.bottlesExpected, deposit: collections.depositExpected ?? 0 }
  for (const { stop, input } of stops) {
    const done = progress[stop.id] ?? []
    if (input.collection?.method === 'CASH' && !done.includes('collection')) {
      totals.cash += input.collection.amount
      totals.deposit += input.collection.depositAmount ?? 0
    }
    if (input.bottles && !done.includes('bottles')) totals.bottles += input.bottles.lines.reduce((sum, line) => sum + line.quantity, 0)
  }
  return totals
}

/**
 * Chuyến về: ghi mọi đơn còn mở rồi đối soát. Bấm lại sau lỗi chỉ ghi tiếp phần còn thiếu;
 * đối chiếu với BE trước khi ghi để phần đã lưu mà mất phản hồi không bị ghi lần hai.
 */
export async function finishTrip(tripId: number, { stops, expected, received, note, knownReceipts, progress }: FinishTripInput) {
  const [trip, before] = await Promise.all([deliveryApi.detail(tripId), collectionApi.get(tripId)])
  if (trip.status === 'COMPLETED') return
  const next: TripProgress = {}
  const failed: Record<number, string> = {}
  for (const { stop, input } of stops) {
    const done = new Set(progress[stop.id])
    const recorded = trip.orders.find((order) => order.id === stop.id)?.latestAttempt
    if (recorded) done.add('result')
    // Thu vỏ cũng sinh một phiếu 0 đồng, nên chỉ phiếu có tiền mới tính là đã thu tiền.
    const collected = before.receipts.some(
      (receipt) =>
        receipt.orderId === stop.orderId && !knownReceipts.includes(receipt.id) && receipt.amount + (receipt.depositAmount ?? 0) > 0,
    )
    if (collected) done.add('collection')
    try {
      if (recorded && input.result && recorded.outcome !== input.result.outcome) {
        throw new Error(`Đơn đã được ghi là ${recorded.outcome === 'SUCCESS' ? 'giao thành công' : 'giao thất bại'}.`)
      }
      await finishStop(tripId, stop, input, done)
    } catch (error) {
      failed[stop.id] = (error as Error).message
    }
    next[stop.id] = [...done]
  }
  const count = Object.keys(failed).length
  if (count) throw new FinishTripError(`Còn ${count} đơn chưa ghi được nên chuyến chưa hoàn tất.`, next, failed)

  try {
    const now = await collectionApi.get(tripId)
    if (now.cashExpected !== expected.cash || now.bottlesExpected !== expected.bottles || (now.depositExpected ?? 0) !== expected.deposit) {
      throw new Error('Số phải nộp vừa thay đổi. Kiểm lại rồi bấm Hoàn tất chuyến.')
    }
    const settlement: SettlementInput = {
      cashReported: expected.cash,
      cashConfirmed: received.cash,
      bottlesExpected: expected.bottles,
      bottlesConfirmed: received.bottles,
      depositReported: expected.deposit,
      depositConfirmed: received.deposit,
      note,
    }
    await deliveryApi.settle(tripId, settlement)
  } catch (error) {
    throw new FinishTripError((error as Error).message, next)
  }
}
