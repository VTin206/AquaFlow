import { Alert, Steps, Tag } from 'antd'
import { isFailedDelivery, orderStatusLabels, type LiveOrder } from '@/features/live/orderApi'
import { progressSteps } from './orderProgressSteps'

/** `showStatus={false}` khi nơi đặt đã hiện trạng thái đơn, tránh lặp lại. */
export function OrderProgress({ order, showStatus = true }: { order: Pick<LiveOrder, 'status' | 'fulfillmentType' | 'deliveryFailed'>; showStatus?: boolean }) {
  const failed = isFailedDelivery(order)
  if (order.status === 'CANCELLED' && !failed) return <Alert showIcon type="warning" title="Đơn hàng đã hủy" />
  const { states, current } = progressSteps(failed ? { ...order, status: 'OUT_FOR_DELIVERY' } : order)
  return (
    <div style={{ marginBottom: 20 }}>
      {showStatus && <Tag color={['DELIVERED', 'COMPLETED'].includes(order.status) ? 'green' : 'blue'}>{orderStatusLabels[order.status]}</Tag>}
      <Steps
        size="small"
        current={current}
        status={failed ? 'error' : ['DELIVERED', 'COMPLETED'].includes(order.status) ? 'finish' : 'process'}
        items={states.map((state) => ({
          title: state === 'DELIVERED' && order.fulfillmentType === 'COUNTER' ? 'Đã nhận hàng' : orderStatusLabels[state],
        }))}
      />
    </div>
  )
}
