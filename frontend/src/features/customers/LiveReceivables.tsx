import { useState } from 'react'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Grid, Input, Modal, Skeleton, Table, Tag } from 'antd'
import { Search } from 'lucide-react'
import { useStaff } from '@/features/auth/useStaff'
import { paymentApi, type CustomerBalance } from '@/features/live/paymentApi'
import { OrderDetails } from '@/features/orders/components/OrderDetails'
import { QueryError } from '@/shared/components/QueryError'
import { ViewButton } from '@/shared/components/ViewButton'
import { modalWidth } from '@/shared/utils/modal'
import { Money } from '@/shared/components/Money'
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue'
import { serverTablePagination, tablePagination } from '@/shared/utils/table'

/** Số tiền trong bảng công nợ; 0 thì in nhạt để khoản cần xử lý nổi lên. */
const amount = (tone: 'due' | 'refund') => (value: number) =>
  value > 0 ? <Money value={value} tone={tone} /> : <span className="af-text-muted">0 ₫</span>

/** Khách còn phải thu hoặc cần hoàn tiền, gồm cả khách đã lưu trữ. */
export function LiveReceivables() {
  const staff = useStaff()
  const narrow = Grid.useBreakpoint().md === false
  const [customer, setCustomer] = useState<CustomerBalance>()
  const [orderId, setOrderId] = useState<number>()
  const allowed = staff?.role === 'ADMIN' || staff?.role === 'SALES_STAFF'
  const [search, setSearch] = useState('')
  const q = useDebouncedValue(search)
  // Đổi từ khóa thì về trang đầu.
  const [paging, setPaging] = useState({ q, page: 0, size: tablePagination.defaultPageSize ?? 10 })
  const page = paging.q === q ? paging.page : 0
  const query = { page, size: paging.size, q }
  const customers = useQuery({
    queryKey: ['live', 'customer-balances', staff?.name, staff?.role, query],
    queryFn: () => paymentApi.customers(query),
    enabled: allowed,
    refetchInterval: 30000,
    placeholderData: keepPreviousData,
  })
  const orders = useQuery({
    queryKey: ['live', 'receivables', staff?.name, staff?.role, customer?.customerId],
    queryFn: () => paymentApi.receivables(customer!.customerId),
    enabled: allowed && !!customer,
  })
  return (
    <>
      <div className="af-toolbar">
        <div className="af-toolbar-end">
          <Input
            allowClear
            prefix={<Search size={16} className="af-input-icon" />}
            placeholder="Tìm tên, số điện thoại..."
            aria-label="Tìm khách còn công nợ"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
            className="af-search"
          />
        </div>
      </div>
      {customers.isError ? (
        <QueryError error={customers.error} onRetry={customers.refetch} />
      ) : (
        <Table
          className="af-data-table af-table-flush af-table-dense"
          size="middle"
          rowKey="customerId"
          loading={customers.isPending || (customers.isFetching && customers.isPlaceholderData)}
          dataSource={customers.data?.items}
          pagination={serverTablePagination({
            page,
            size: paging.size,
            total: customers.data?.total ?? 0,
            onChange: (next, size) => setPaging({ q, page: next, size }),
          })}
          scroll={narrow ? undefined : { x: 640 }}
          locale={{ emptyText: q.trim() ? 'Không tìm thấy khách phù hợp.' : 'Không còn khoản phải thu hoặc tiền cần hoàn.' }}
          columns={[
            {
              title: 'Khách hàng',
              render: (_, item) => (
                <span className="af-name-with-tag">
                  <button type="button" className="af-link-button" onClick={() => setCustomer(item)}>
                    {item.name}
                  </button>
                  {!item.active && <Tag className="af-inactive-tag">Đã lưu trữ</Tag>}
                </span>
              ),
            },
            {
              title: 'Còn phải thu',
              dataIndex: 'due',
              align: 'right',
              width: narrow ? undefined : 180,
              render: (due: number, item) => (
                <>
                  {amount('due')(due)}
                  {/* Điện thoại gộp tiền cần hoàn vào cùng ô để bảng khỏi kéo ngang. */}
                  {narrow && item.refundDue > 0 && (
                    <div>
                      <Money value={item.refundDue} tone="refund" prefix="Hoàn " />
                    </div>
                  )}
                </>
              ),
            },
            { title: 'Cần hoàn khách', dataIndex: 'refundDue', align: 'right', width: 180, responsive: ['md'], render: amount('refund') },
            {
              title: 'Thao tác',
              key: 'actions',
              width: 112,
              align: 'center' as const,
              // Điện thoại: bấm vào tên khách, bỏ cột này để khỏi kéo ngang.
              responsive: ['md'],
              render: (_, item) => <ViewButton title="Xem công nợ" subject={item.name} onClick={() => setCustomer(item)} />,
            },
          ]}
        />
      )}
      <Modal
        open={!!customer}
        title={`Công nợ · ${customer?.name ?? ''}`}
        footer={null}
        onCancel={() => setCustomer(undefined)}
        width={modalWidth.medium}
        centered
      >
        {orders.isPending ? (
          <Skeleton active />
        ) : orders.isError ? (
          <QueryError error={orders.error} onRetry={orders.refetch} />
        ) : (
          <Table
            className="af-data-table"
            rowKey="orderId"
            size="small"
            dataSource={orders.data}
            pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
            scroll={narrow ? undefined : { x: 560 }}
            locale={{ emptyText: 'Không có đơn nào còn phải thu hoặc cần hoàn.' }}
            columns={[
              {
                title: 'Đơn hàng',
                render: (_, item) => (
                  <button type="button" className="af-link-button" onClick={() => setOrderId(item.orderId)}>
                    {item.orderCode}
                  </button>
                ),
              },
              { title: 'Đã thu', dataIndex: 'paid', render: (value: number) => <Money value={value} />, align: 'right' },
              {
                title: 'Còn phải thu',
                dataIndex: 'due',
                align: 'right',
                render: (due: number, item) => (
                  <>
                    {amount('due')(due)}
                    {narrow && item.refundDue > 0 && (
                      <div>
                        <Money value={item.refundDue} tone="refund" prefix="Hoàn " />
                      </div>
                    )}
                  </>
                ),
              },
              { title: 'Cần hoàn', dataIndex: 'refundDue', render: amount('refund'), align: 'right', responsive: ['md'] },
              {
                title: 'Thao tác',
                key: 'actions',
                // Điện thoại: bấm mã đơn để xem, như bảng công nợ bên ngoài.
                responsive: ['md'],
                width: 112,
                align: 'center' as const,
                render: (_, item) => <ViewButton subject={`đơn ${item.orderCode}`} onClick={() => setOrderId(item.orderId)} />,
              },
            ]}
          />
        )}
      </Modal>
      {orderId !== undefined && <OrderDetails id={String(orderId)} onClose={() => setOrderId(undefined)} />}
    </>
  )
}
