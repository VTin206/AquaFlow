import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Button, Collapse, Segmented, Skeleton, Table, Tag } from 'antd'
import { useStaff } from '@/features/auth/useStaff'
import { paymentApi, sepayResultLabels, type SepayTransaction } from '@/features/live/paymentApi'
import { OrderDetails } from '@/features/orders/components/OrderDetails'
import { QueryError } from '@/shared/components/QueryError'
import { currency } from '@/shared/utils/format'

const resultColor = (result: SepayTransaction['result']) => (result === 'MATCHED' ? 'green' : result === 'OUTGOING' ? 'default' : 'orange')

/** Chuyển khoản SePay chưa tự ghi vào đơn (sai mã, thiếu/thừa tiền...): nhân viên mở đơn để ghi thu hoặc hoàn tay. */
export function LiveSepayTransactions() {
  const staff = useStaff()
  const allowed = staff?.role === 'ADMIN' || staff?.role === 'SALES_STAFF'
  const [filter, setFilter] = useState<'review' | 'all'>('review')
  const [orderId, setOrderId] = useState<number>()
  const transactions = useQuery({
    queryKey: ['live', 'sepay-transactions', staff?.name, staff?.role],
    queryFn: paymentApi.sepayTransactions,
    enabled: allowed,
    refetchInterval: 30000,
  })
  if (!allowed) return null
  const rows = (transactions.data ?? []).filter((item) => filter === 'all' || item.result !== 'MATCHED')
  const pending = (transactions.data ?? []).filter((item) => item.result !== 'MATCHED' && item.result !== 'OUTGOING').length
  return (
    <>
      <Collapse
        style={{ marginBottom: 16 }}
        items={[
          {
            key: 'sepay',
            label: <>Chuyển khoản SePay cần đối soát {pending > 0 && <Tag color="orange">{pending}</Tag>}</>,
            children: transactions.isPending ? (
              <Skeleton active />
            ) : transactions.isError ? (
              <QueryError error={transactions.error} onRetry={transactions.refetch} />
            ) : (
              <>
                <Segmented<'review' | 'all'>
                  value={filter}
                  onChange={setFilter}
                  options={[
                    { value: 'review', label: 'Cần đối soát' },
                    { value: 'all', label: 'Tất cả' },
                  ]}
                  style={{ marginBottom: 12 }}
                />
                <Table
                  rowKey="id"
                  size="small"
                  dataSource={rows}
                  pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
                  scroll={{ x: 640 }}
                  locale={{ emptyText: filter === 'review' ? 'Không có giao dịch cần đối soát.' : 'Chưa nhận giao dịch nào.' }}
                  columns={[
                    {
                      title: 'Thời gian',
                      dataIndex: 'receivedAt',
                      width: 140,
                      render: (value: string) => new Date(value).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short' }),
                    },
                    { title: 'Số tiền', dataIndex: 'amount', align: 'right', width: 110, render: currency },
                    { title: 'Nội dung', dataIndex: 'content', ellipsis: true },
                    {
                      title: 'Kết quả',
                      dataIndex: 'result',
                      width: 170,
                      render: (result: SepayTransaction['result']) => <Tag color={resultColor(result)}>{sepayResultLabels[result]}</Tag>,
                    },
                    {
                      title: 'Đơn',
                      dataIndex: 'orderCode',
                      width: 120,
                      render: (code: string | null, item) =>
                        code && item.orderId !== null ? (
                          <Button type="link" onClick={() => setOrderId(item.orderId!)}>
                            {code}
                          </Button>
                        ) : (
                          '—'
                        ),
                    },
                  ]}
                />
              </>
            ),
          },
        ]}
      />
      {orderId !== undefined && <OrderDetails id={String(orderId)} onClose={() => setOrderId(undefined)} />}
    </>
  )
}
