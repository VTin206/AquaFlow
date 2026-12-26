import { useState } from 'react'
import dayjs from 'dayjs'
import { Segmented, Table, Tag } from 'antd'
import { sepayResultLabels, type SepayTransaction } from '@/features/live/paymentApi'
import { OrderDetails } from '@/features/orders/components/OrderDetails'
import { QueryError } from '@/shared/components/QueryError'
import { CountLabel } from '@/shared/components/CountLabel'
import { Money } from '@/shared/components/Money'
import { needsReview, useSepayTransactions } from './useSepayTransactions'
import { tablePagination } from '@/shared/utils/table'

const resultColor = (result: SepayTransaction['result']) => (result === 'MATCHED' ? 'green' : result === 'OUTGOING' ? 'default' : 'orange')

/** Chuyển khoản SePay chưa tự ghi vào đơn (sai mã, thiếu/thừa tiền...): nhân viên mở đơn để ghi thu hoặc hoàn tay. */
export function LiveSepayTransactions() {
  const [filter, setFilter] = useState<'review' | 'all'>('review')
  const [orderId, setOrderId] = useState<number>()
  const transactions = useSepayTransactions()
  const all = transactions.data ?? []
  const review = all.filter(needsReview)
  return (
    <>
      <div className="af-toolbar">
        <Segmented<'review' | 'all'>
          value={filter}
          onChange={setFilter}
          options={[
            { value: 'review', label: <CountLabel label="Cần đối soát" count={review.length} urgent tone="warning" /> },
            { value: 'all', label: <CountLabel label="Tất cả" count={all.length} /> },
          ]}
        />
      </div>
      {transactions.isError ? (
        <QueryError error={transactions.error} onRetry={transactions.refetch} />
      ) : (
        <Table
          key={filter}
          className="af-data-table af-table-flush af-table-dense"
          size="middle"
          rowKey="id"
          loading={transactions.isPending}
          dataSource={filter === 'all' ? all : review}
          pagination={tablePagination}
          scroll={{ x: 790 }}
          locale={{ emptyText: filter === 'review' ? 'Không có giao dịch cần đối soát.' : 'Chưa nhận giao dịch nào.' }}
          columns={[
            {
              title: 'Thời gian',
              dataIndex: 'receivedAt',
              width: 180,
              render: (value: string) => dayjs(value).format('HH:mm DD/MM/YYYY'),
            },
            { title: 'Nội dung', dataIndex: 'content', ellipsis: true },
            { title: 'Số tiền', dataIndex: 'amount', align: 'right', width: 140, render: (value: number) => <Money value={value} /> },
            {
              title: 'Kết quả',
              dataIndex: 'result',
              width: 190,
              render: (result: SepayTransaction['result']) => <Tag color={resultColor(result)}>{sepayResultLabels[result]}</Tag>,
            },
            {
              title: 'Đơn',
              dataIndex: 'orderCode',
              width: 130,
              render: (code: string | null, item) =>
                code && item.orderId !== null ? (
                  <button type="button" className="af-link-button" onClick={() => setOrderId(item.orderId!)}>
                    {code}
                  </button>
                ) : (
                  <span className="af-text-muted">Chưa rõ đơn</span>
                ),
            },
          ]}
        />
      )}
      {orderId !== undefined && <OrderDetails id={String(orderId)} onClose={() => setOrderId(undefined)} />}
    </>
  )
}
