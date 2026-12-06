import { useState } from 'react'
import { Select, Space, Tag } from 'antd'
import { ViewButton } from '@/shared/components/ViewButton'
import { MobileRecordList } from '@/shared/components/MobileRecordList'
import type { ServerPagination } from '@/shared/utils/table'
import { Money } from '@/shared/components/Money'
import { amountDue, deliveryTimingOf, paymentLabel, type Order } from '../types'
import { LateTag } from './LateTag'
import { OrderNextAction } from './OrderNextAction'
import { OrderStatusTag } from './OrderStatusTag'
import { formatPhone } from '@/shared/utils/format'

type OrderCardsProps = {
  orders: Order[]
  loading?: boolean
  compact: boolean
  emptyText: string
  onDetails: (id: string) => void
  filterKey?: string
  /** BE đã phân trang: chỉ hiện trang hiện tại, bỏ ô sắp xếp (chỉ sắp được trong một trang). */
  server?: ServerPagination
}
type Sort = 'default' | 'total' | 'due'

export function OrderCards({ orders, loading, compact, emptyText, onDetails, filterKey, server }: OrderCardsProps) {
  const [sort, setSort] = useState<Sort>('default')
  const sorted = [...orders].sort((a, b) =>
    sort === 'total'
      ? b.total - a.total
      : sort === 'due'
        ? (b.status === 'Đã hủy' ? 0 : amountDue(b)) - (a.status === 'Đã hủy' ? 0 : amountDue(a))
        : 0,
  )

  return (
    <MobileRecordList
      key={JSON.stringify([sort, filterKey])}
      items={sorted}
      rowKey={(order) => order.id}
      loading={loading}
      emptyText={emptyText}
      label="Danh sách đơn hàng"
      paginate={!compact}
      server={server}
      controls={
        !compact &&
        !server && (
          <Select<Sort>
            aria-label="Sắp xếp đơn hàng"
            value={sort}
            onChange={setSort}
            options={[
              { value: 'default', label: 'Ưu tiên xử lý' },
              { value: 'total', label: 'Tổng tiền: cao trước' },
              { value: 'due' as const, label: 'Còn phải thu: cao trước' },
            ]}
          />
        )
      }
      renderItem={(order) => (
        <article className="af-record" aria-label={`Đơn ${order.code ?? order.id}`}>
          <div className="af-record-heading">
            <strong>{order.code ?? order.id}</strong>
            <TimingLine order={order} />
          </div>
          <h3>{order.customer}</h3>
          <p className="af-record-meta">
            {order.method}
            {order.phone && <a href={`tel:${order.phone.replace(/[\s().-]/g, '')}`}>{formatPhone(order.phone)}</a>}
          </p>
          <Space size={[4, 4]} wrap>
            <OrderStatusTag status={order.status} method={order.method} />
            {order.lastAttemptFailed && order.status !== 'Giao thất bại' && <Tag color="red">Giao thất bại</Tag>}
            <LateTag order={order} />
          </Space>
          <dl className="af-record-facts">
            <dt>Tổng tiền</dt>
            <dd>
              <Money value={order.total} />
            </dd>
            {order.status !== 'Đã hủy' && (
              <>
                <dt>Còn phải thu</dt>
                <dd>
                  <Money value={amountDue(order)} tone={amountDue(order) > 0 ? 'due' : 'paid'} />
                </dd>
              </>
            )}
          </dl>
          <p className="af-record-meta">{paymentLabel(order)}</p>
          <div className="af-record-actions">
            <ViewButton subject={`đơn ${order.code ?? order.id}`} size="middle" onClick={() => onDetails(order.id)} />
            {!compact && <OrderNextAction order={order} size="middle" />}
          </div>
        </article>
      )}
    />
  )
}

/** Giờ cần giao, kèm lúc đặt (hoặc thời gian chờ xác nhận) ở dòng nhỏ. */
function TimingLine({ order }: { order: Order }) {
  const { main, sub } = deliveryTimingOf(order)
  return (
    <span>
      <span className={`af-timing is-${main.tone}`} title={main.title}>
        {main.label}
      </span>
      <small title={sub.title}> · {sub.label}</small>
    </span>
  )
}
