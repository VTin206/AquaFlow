import { useState } from 'react'
import { App, Button, Modal, Popconfirm, Segmented, Space, Table, Tag, Tooltip, Typography } from 'antd'
import { Pencil } from 'lucide-react'
import { CountLabel } from '@/shared/components/CountLabel'
import { QueryError } from '@/shared/components/QueryError'
import { currency } from '@/shared/utils/format'
import { serverTablePagination, tablePagination } from '@/shared/utils/table'
import { isoToVnDate } from '../expiry'
import { useReceiptAction, useReceiptPage, type ReceiptLineView, type ReceiptStatus, type ReceiptView } from '../useInventory'
import { ReceiptResult } from './ReceiveStockModal'
import { modalWidth } from '@/shared/utils/modal'

type ReceiptFilter = 'all' | ReceiptStatus

const statusTags: Record<ReceiptStatus, { color: string; label: string }> = {
  DRAFT: { color: 'blue', label: 'Nháp' },
  CONFIRMED: { color: 'green', label: 'Đã nhập kho' },
  CANCELLED: { color: 'default', label: 'Đã hủy' },
}

/** Danh sách phiếu nhập; mở rộng một dòng để xem từng lô đã kiểm nhận. Phiếu nháp được sửa, nhập kho hoặc hủy tại đây. */
export function ReceiptsPanel({ onEdit }: { onEdit: (receipt: ReceiptView) => void }) {
  const { message } = App.useApp()
  const [filter, setFilter] = useState<ReceiptFilter>('all')
  // Đổi bộ lọc thì về trang đầu, cỡ trang giữ nguyên.
  const [paging, setPaging] = useState({ filter, page: 0, size: tablePagination.defaultPageSize ?? 10 })
  const page = paging.filter === filter ? paging.page : 0
  const receiptsQuery = useReceiptPage({ status: filter === 'all' ? undefined : filter, page, size: paging.size })
  const action = useReceiptAction()
  const [result, setResult] = useState<ReceiptView>()
  if (receiptsQuery.isError) return <QueryError error={receiptsQuery.error} onRetry={receiptsQuery.refetch} />

  const counts = receiptsQuery.data?.statusCounts
  const count = (status: ReceiptStatus) => counts?.[status] ?? 0
  const totalReceipts = count('DRAFT') + count('CONFIRMED') + count('CANCELLED')
  const visible = receiptsQuery.data?.items ?? []
  const run = (receipt: ReceiptView, kind: 'confirm' | 'cancel') =>
    action.mutate(
      { id: receipt.id, action: kind },
      {
        onSuccess: (updated) => (kind === 'confirm' ? setResult(updated) : message.success(`Đã hủy phiếu ${updated.code}.`)),
        onError: (error) => message.error(error.message),
      },
    )

  return (
    <>
      <div className="af-toolbar">
        <Segmented<ReceiptFilter>
          value={filter}
          onChange={setFilter}
          options={[
            { value: 'all', label: <CountLabel label="Tất cả" count={totalReceipts} /> },
            { value: 'DRAFT', label: <CountLabel label="Nháp" count={count('DRAFT')} urgent tone="warning" /> },
            { value: 'CONFIRMED', label: <CountLabel label="Đã nhập kho" count={count('CONFIRMED')} tone="success" /> },
            { value: 'CANCELLED', label: <CountLabel label="Đã hủy" count={count('CANCELLED')} tone="danger" /> },
          ]}
        />
      </div>
      <Table<ReceiptView>
        className="af-data-table af-table-flush af-table-dense af-table-snug"
        size="middle"
        tableLayout="fixed"
        scroll={{ x: 1000 }}
        rowKey="id"
        loading={receiptsQuery.isPending || (receiptsQuery.isFetching && receiptsQuery.isPlaceholderData)}
        dataSource={visible}
        pagination={serverTablePagination({
          page,
          size: paging.size,
          total: receiptsQuery.data?.total ?? 0,
          onChange: (next, size) => setPaging({ filter, page: next, size }),
        })}
        locale={{ emptyText: totalReceipts ? 'Không có phiếu phù hợp.' : 'Chưa có phiếu nhập.' }}
        expandable={{
          expandedRowRender: (receipt) => (
            <>
              <Table<ReceiptLineView>
                rowKey={(line) => `${line.productId}-${line.lotCode}`}
                className="af-receipt-lines"
                size="small"
                pagination={false}
                // Phiếu nhiều dòng: danh sách tự cuộn trong khung, không kéo dài cả trang.
                scroll={{ y: 320 }}
                dataSource={receipt.lines}
                columns={[
                  { title: 'Sản phẩm', dataIndex: 'productName', ellipsis: true },
                  { title: 'Mã lô', dataIndex: 'lotCode', width: 200, ellipsis: true, render: (code?: string) => code ?? '—' },
                  { title: 'Hạn dùng', dataIndex: 'expiryDate', width: 110, render: (date?: string) => (date ? isoToVnDate(date) : '—') },
                  { title: 'Thực nhận', dataIndex: 'received', width: 95, align: 'right' },
                  {
                    title: 'Hỏng',
                    dataIndex: 'damaged',
                    width: 70,
                    align: 'right',
                    render: (damaged: number) => (damaged ? <Typography.Text type="danger">{damaged}</Typography.Text> : 0),
                  },
                  { title: 'Giá vốn', dataIndex: 'costPrice', width: 110, align: 'right', render: currency },
                ]}
              />
              {receipt.note && <p className="af-form-hint af-receipt-note">Ghi chú: {receipt.note}</p>}
            </>
          ),
        }}
        columns={[
          {
            title: 'Phiếu',
            dataIndex: 'code',
            width: 105,
            // Số dòng hàng ghi dưới mã phiếu để cột Nhà cung cấp đủ rộng, không phải cuộn ngang.
            render: (code: string, receipt) => (
              <div className="af-cell-stack">
                <strong className="af-nowrap">{code}</strong>
                <small>{receipt.lines.length} dòng hàng</small>
              </div>
            ),
          },
          {
            title: 'Ngày nhận',
            dataIndex: 'receivedAt',
            width: 178,
            // Người nhận ghi dưới ngày để bảng vừa khung, không phải cuộn ngang.
            render: (date: string, receipt) => (
              <div className="af-cell-stack">
                <span className="af-nowrap">{isoToVnDate(date)}</span>
                {receipt.receiver && (
                  <small className="af-cell-truncate" title={receipt.receiver}>
                    {receipt.receiver}
                  </small>
                )}
              </div>
            ),
          },
          {
            title: 'Nhà cung cấp',
            dataIndex: 'supplierName',
            render: (name: string) => (
              <span className="af-cell-clamp" title={name}>
                {name}
              </span>
            ),
          },
          {
            title: 'Trạng thái',
            dataIndex: 'status',
            width: 115,
            render: (status: ReceiptStatus) => <Tag color={statusTags[status].color}>{statusTags[status].label}</Tag>,
          },
          {
            title: 'Kiểm nhận',
            key: 'check',
            width: 95,
            render: (_, receipt) => {
              const damaged = receipt.lines.reduce((sum, line) => sum + line.damaged, 0)
              return damaged ? (
                <Tag color="orange">{damaged} hỏng</Tag>
              ) : receipt.note ? (
                <Tag color="gold">Có ghi chú</Tag>
              ) : (
                <Tag color="green">Đạt</Tag>
              )
            },
          },
          {
            title: 'Giá trị nhập',
            dataIndex: 'total',
            width: 145,
            align: 'right',
            render: (total: number) => <span className="af-money">{currency(total)}</span>,
          },
          {
            title: 'Thao tác',
            key: 'actions',
            width: 185,
            render: (_: unknown, receipt: ReceiptView) =>
              receipt.status === 'DRAFT' && (
                <Space size={4}>
                  <Popconfirm
                    title={`Nhập kho phiếu ${receipt.code}?`}
                    description="Hàng đạt được cộng vào tồn; sau đó không sửa hoặc hủy phiếu được."
                    okText="Nhập kho"
                    cancelText="Chưa"
                    onConfirm={() => run(receipt, 'confirm')}
                  >
                    <Button
                      size="small"
                      type="primary"
                      loading={action.isPending && action.variables?.id === receipt.id && action.variables.action === 'confirm'}
                      disabled={action.isPending}
                    >
                      Nhập kho
                    </Button>
                  </Popconfirm>
                  <Tooltip title="Sửa phiếu">
                    <Button
                      size="small"
                      icon={<Pencil size={15} />}
                      aria-label={`Sửa phiếu ${receipt.code}`}
                      disabled={action.isPending}
                      onClick={() => onEdit(receipt)}
                    />
                  </Tooltip>
                  <Popconfirm
                    title={`Hủy phiếu ${receipt.code}?`}
                    description="Phiếu đã hủy không dùng lại được."
                    okText="Hủy phiếu"
                    okButtonProps={{ danger: true }}
                    cancelText="Không"
                    onConfirm={() => run(receipt, 'cancel')}
                  >
                    <Button
                      size="small"
                      danger
                      type="text"
                      loading={action.isPending && action.variables?.id === receipt.id && action.variables.action === 'cancel'}
                      disabled={action.isPending}
                    >
                      Hủy
                    </Button>
                  </Popconfirm>
                </Space>
              ),
          },
        ]}
      />
      <Modal
        open={result !== undefined}
        title="Kết quả nhập kho"
        width={modalWidth.medium}
        footer={null}
        onCancel={() => setResult(undefined)}
        destroyOnHidden
      >
        {result && <ReceiptResult receipt={result} onClose={() => setResult(undefined)} />}
      </Modal>
    </>
  )
}
