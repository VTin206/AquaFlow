import { useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Alert, App, Button, Checkbox, Form, InputNumber, Modal, Select, Skeleton, Space, Table, Tag } from 'antd'
import dayjs from 'dayjs'
import { useStaff } from '@/features/auth/useStaff'
import { bottleLedgerApi, type BottleInput, type BottleLedger, type BottleLedgerEntry } from '@/features/live/bottleLedgerApi'
import { can } from '@/features/auth/permissions'
import { invalidateLiveData } from '@/features/live/invalidateLiveData'
import { QueryError } from '@/shared/components/QueryError'
import { useConfirm } from '@/shared/components/confirm'
import { useConfirmDiscard } from '@/shared/hooks/useConfirmDiscard'
import { currency } from '@/shared/utils/format'
import { customerKeys } from './useCustomers'
import { TextArea } from '@/shared/components/TextArea'

const labels: Record<string, string> = {
  GIVE: 'Giao vỏ',
  RECEIVE: 'Thu vỏ',
  LOSS: 'Mất / vỡ',
  COLLECT: 'Thu cọc',
  REFUND: 'Hoàn cọc',
  ADJUST_GIVE: 'Điều chỉnh tăng vỏ',
  ADJUST_RECEIVE: 'Điều chỉnh giảm vỏ',
  ADJUST_COLLECT: 'Điều chỉnh tăng cọc',
  ADJUST_REFUND: 'Điều chỉnh giảm cọc',
  VOID: 'Hủy giao dịch',
}
/** Số có dấu trong sổ: +2, −50.000 ₫; dòng không đổi thì để trống. */
const signed = (value: number, format: (value: number) => string) => (value ? `${value > 0 ? '+' : '−'}${format(Math.abs(value))}` : '')

type Draft = Omit<BottleInput, 'requestId' | 'kind'>

function BottleForm({
  kind,
  ledger,
  record,
  onClose,
}: {
  kind: BottleInput['kind']
  ledger: BottleLedger
  record: (input: BottleInput) => Promise<unknown>
  onClose: () => void
}) {
  const [form] = Form.useForm<Draft>()
  const { message } = App.useApp()
  const ask = useConfirm()
  const discard = useConfirmDiscard(form, onClose)
  const client = useQueryClient()
  const pending = useRef(false)
  const retry = useRef<{ payload: string; id: string } | null>(null)
  const typeId = Form.useWatch('bottleTypeId', form)
  const type = ledger.types.find((t) => t.bottleTypeId === typeId)
  const counts = ['GIVE', 'RECEIVE', 'LOSS'].includes(kind)
  const types = ledger.types.filter((t) => (kind === 'GIVE' ? t.active : t.held > 0))
  const save = useMutation({
    mutationFn: record,
    onSuccess: async () => {
      message.success('Đã ghi vào sổ vỏ và tiền cọc.')
      await Promise.all([invalidateLiveData(client), client.invalidateQueries({ queryKey: customerKeys.all })])
      onClose()
    },
    onError: (error: Error) => {
      message.error(error.message)
      void invalidateLiveData(client)
    },
    onSettled: () => {
      pending.current = false
    },
  })
  return (
    <Modal
      open
      centered
      title={labels[kind]}
      onCancel={() => {
        if (!save.isPending) discard()
      }}
      onOk={() => form.submit()}
      okText="Xác nhận ghi nhận"
      cancelText="Hủy"
      confirmLoading={save.isPending}
      cancelButtonProps={{ disabled: save.isPending }}
    >
      <p>
        {kind === 'GIVE'
          ? 'Dùng cho giao vỏ ngoài luồng giao hàng hoặc bàn giao tại quầy. Chuyến giao có liên kết đã tự ghi vỏ khi giao thành công; không ghi lại. Ghi rõ mã đơn hoặc lý do để đối chiếu.'
          : kind === 'LOSS'
            ? 'Giảm số vỏ khách giữ và cấn trừ cọc theo nghĩa vụ của số vỏ mất/vỡ, tối đa bằng cọc đang giữ. Không phải hoàn tiền cho khách.'
            : kind === 'RECEIVE'
              ? 'Ghi nhận vỏ thực tế đã thu về. Hoàn tiền cọc là thao tác riêng sau khi kiểm tra số dư.'
              : 'Chỉ xác nhận sau khi đã thực tế thu hoặc hoàn tiền. Tiền cọc được theo dõi riêng với tiền mua nước.'}
      </p>
      <Form
        form={form}
        layout="vertical"
        disabled={save.isPending}
        initialValues={counts ? { quantity: 1 } : { amount: kind === 'REFUND' ? ledger.balance.refundable : undefined }}
        onFinish={async (values) => {
          if (pending.current) return
          // Sổ vỏ và cọc chỉ cộng dồn, không xóa dòng đã ghi: nhắc lại nội dung trước khi ghi.
          pending.current = true
          const ok = await ask({
            title: `${labels[kind]}: ${
              counts
                ? `${values.quantity} vỏ ${ledger.types.find((t) => t.bottleTypeId === values.bottleTypeId)?.name ?? ''}`
                : currency(values.amount ?? 0)
            }?`,
            content: <p>Dòng đã ghi vào sổ vỏ và tiền cọc không xóa được; sai thì phải ghi điều chỉnh.</p>,
            okText: 'Ghi vào sổ',
            danger: kind === 'LOSS' || kind === 'REFUND',
          })
          pending.current = false
          if (!ok) return
          const draft = { kind, ...values, note: values.note?.trim() || undefined }
          const payload = JSON.stringify(draft)
          if (retry.current?.payload !== payload) retry.current = { payload, id: crypto.randomUUID() }
          pending.current = true
          save.mutate({ ...draft, requestId: retry.current.id })
        }}
      >
        {kind === 'RECEIVE' && (
          <Form.Item>
            <Checkbox disabled>Thu hồi tận nơi (chưa hỗ trợ)</Checkbox>
          </Form.Item>
        )}
        {counts ? (
          <>
            <Form.Item name="bottleTypeId" label="Loại vỏ" rules={[{ required: true, message: 'Chọn loại vỏ.' }]}>
              <Select options={types.map((t) => ({ value: t.bottleTypeId, label: `${t.name} · đang giữ ${t.held} vỏ` }))} />
            </Form.Item>
            <Form.Item
              name="quantity"
              label="Số vỏ"
              rules={[
                { required: true, message: 'Nhập số vỏ.' },
                {
                  type: 'integer',
                  min: 1,
                  max: kind === 'GIVE' ? 2147483647 : type?.held,
                  message: 'Số vỏ phải nguyên dương và không vượt số đang giữ.',
                },
              ]}
            >
              <InputNumber min={1} max={kind === 'GIVE' ? 2147483647 : type?.held} precision={0} />
            </Form.Item>
          </>
        ) : (
          <Form.Item
            name="amount"
            label={kind === 'REFUND' ? `Số tiền hoàn (tối đa ${currency(ledger.balance.refundable)})` : 'Số tiền cọc (₫)'}
            rules={[
              { required: true, message: 'Nhập số tiền.' },
              {
                type: 'number',
                min: 0.01,
                max: kind === 'REFUND' ? ledger.balance.refundable : 999999999999.99,
                message: 'Số tiền vượt giới hạn cho phép.',
              },
            ]}
          >
            <InputNumber
              min={0.01}
              max={kind === 'REFUND' ? ledger.balance.refundable : 999999999999.99}
              precision={2}
              style={{ width: '100%' }}
            />
          </Form.Item>
        )}
        <Form.Item
          name="note"
          label="Lý do / mã đơn để đối chiếu"
          rules={[
            { required: ['GIVE', 'LOSS', 'REFUND'].includes(kind), whitespace: true, message: 'Nhập lý do hoặc mã đơn.' },
            { max: 300 },
          ]}
        >
          <TextArea rows={2} maxLength={300} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** Hủy giao dịch vỏ/cọc ghi nhầm: ghi một dòng đảo ngược, lịch sử giữ cả hai dòng. */
function VoidEntryModal({ customerId, entry, onClose }: { customerId: number; entry: BottleLedgerEntry; onClose: () => void }) {
  const [form] = Form.useForm<{ reason: string }>()
  const { message } = App.useApp()
  const client = useQueryClient()
  // Một mã cho mỗi lần mở cửa sổ: bấm lại khi mạng chậm không tạo hai dòng hủy.
  const [requestId] = useState(() => crypto.randomUUID())
  const save = useMutation({
    mutationFn: (reason: string) => bottleLedgerApi.void(customerId, entry.id, requestId, reason),
    onSuccess: async () => {
      await invalidateLiveData(client)
      message.success('Đã hủy giao dịch.')
      onClose()
    },
    onError: (error: Error) => message.error(error.message),
  })
  return (
    <Modal
      open
      centered
      title={`Hủy giao dịch: ${labels[entry.kind] ?? entry.kind}`}
      okText="Hủy giao dịch"
      okButtonProps={{ danger: true }}
      cancelText="Không"
      onOk={() => form.submit()}
      confirmLoading={save.isPending}
      onCancel={() => !save.isPending && onClose()}
    >
      <p>
        {entry.bottles ? `${entry.bottles > 0 ? '+' : ''}${entry.bottles} vỏ ${entry.bottleType ?? ''}` : ''}
        {entry.bottles && entry.deposit ? ' · ' : ''}
        {entry.deposit ? `Cọc ${currency(entry.deposit)}` : ''} · {new Date(entry.at).toLocaleString('vi-VN')}
      </p>
      <Form form={form} layout="vertical" disabled={save.isPending} onFinish={({ reason }) => save.mutate(reason)}>
        <Form.Item name="reason" label="Lý do hủy" rules={[{ required: true, whitespace: true, message: 'Nhập lý do hủy.' }, { max: 300 }]}>
          <TextArea rows={2} maxLength={300} placeholder="Ví dụ: ghi nhầm khách" />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** Sổ vỏ và tiền cọc của một khách. */
export function LiveBottleLedger({ customerId }: { customerId: number | string }) {
  const staff = useStaff()
  const [kind, setKind] = useState<BottleInput['kind']>()
  const canVoid = !!staff && can(staff.role, 'adjustBottles')
  const [voiding, setVoiding] = useState<BottleLedgerEntry | null>(null)
  const query = useQuery({
    queryKey: ['live', 'bottle-ledger', staff?.name, staff?.role, customerId],
    queryFn: () => bottleLedgerApi.ledger(Number(customerId)),
    refetchInterval: 15000,
  })
  const data = query.data
  if (!data) return query.isError ? <QueryError error={query.error} onRetry={query.refetch} /> : <Skeleton active />
  return (
    <>
      {query.isError && (
        <Alert
          type="warning"
          showIcon
          title="Chưa cập nhật được số dư"
          description={<Button onClick={() => void query.refetch()}>Thử lại</Button>}
        />
      )}
      <dl className="af-ledger-summary">
        <div>
          <dt>Vỏ đang giữ</dt>
          <dd>{data.balance.bottlesHeld} vỏ</dd>
        </div>
        <div>
          <dt>Cọc đang giữ</dt>
          <dd>{currency(data.balance.depositHeld)}</dd>
        </div>
        <div>
          <dt>Cọc cần giữ</dt>
          <dd>{currency(data.balance.requiredDeposit)}</dd>
        </div>
        <div>
          <dt>Có thể hoàn</dt>
          <dd>{currency(data.balance.refundable)}</dd>
        </div>
      </dl>
      <Space wrap className="af-ledger-actions">
        <Button onClick={() => setKind('GIVE')} disabled={!data.balance.active || !data.types.some((t) => t.active)}>
          Giao vỏ
        </Button>
        <Button onClick={() => setKind('RECEIVE')} disabled={data.balance.bottlesHeld <= 0}>
          Thu vỏ
        </Button>
        <Button onClick={() => setKind('COLLECT')}>Thu cọc</Button>
        {staff?.role === 'ADMIN' && (
          <>
            <Button onClick={() => setKind('REFUND')} disabled={data.balance.refundable <= 0}>
              Hoàn cọc
            </Button>
            <Button danger onClick={() => setKind('LOSS')} disabled={data.balance.bottlesHeld <= 0}>
              Báo mất/vỡ
            </Button>
          </>
        )}
        <Button onClick={() => void query.refetch()} loading={query.isFetching}>
          Làm mới
        </Button>
      </Space>
      <Table
        className="af-data-table"
        rowKey="bottleTypeId"
        size="small"
        dataSource={data.types.filter((t) => t.held !== 0)}
        pagination={false}
        scroll={{ x: 400 }}
        locale={{ emptyText: 'Khách không giữ vỏ nào.' }}
        columns={[
          { title: 'Loại vỏ', dataIndex: 'name' },
          { title: 'Đang giữ', dataIndex: 'held', align: 'right' },
          { title: 'Cọc cần giữ', dataIndex: 'liability', render: currency, align: 'right' },
        ]}
      />
      <h3 className="af-ledger-title">Lịch sử vỏ & cọc</h3>
      <Table
        className="af-data-table"
        rowKey="id"
        size="small"
        dataSource={data.entries}
        pagination={{ pageSize: 8, hideOnSinglePage: true }}
        scroll={{ x: 650 }}
        locale={{ emptyText: 'Chưa có giao dịch vỏ hoặc tiền cọc.' }}
        columns={[
          { title: 'Thời điểm', dataIndex: 'at', width: 140, render: (value) => dayjs(value).format('HH:mm DD/MM/YYYY') },
          {
            title: 'Nghiệp vụ',
            render: (_, entry) => (
              <div className="af-cell-stack">
                <span>{labels[entry.kind] ?? entry.kind}</span>
                <small>{[entry.bottleType, entry.note].filter(Boolean).join(' · ')}</small>
              </div>
            ),
          },
          { title: 'Vỏ', dataIndex: 'bottles', align: 'right', width: 70, render: (value: number) => signed(value, String) },
          { title: 'Tiền cọc', dataIndex: 'deposit', align: 'right', width: 120, render: (value: number) => signed(value, currency) },
          { title: 'Người ghi', dataIndex: 'actor' },
          // Chỉ dòng ghi qua sổ (id dạng UUID) mới hủy được; dòng đã hủy, dòng hủy và dòng do chuyến giao ghi thì không.
          ...(canVoid
            ? [
                {
                  title: 'Thao tác',
                  key: 'actions',
                  width: 100,
                  render: (_: unknown, entry: BottleLedgerEntry) =>
                    entry.voided ? (
                      <Tag>Đã hủy</Tag>
                    ) : entry.fromDelivery ? (
                      <Tag>Từ chuyến giao</Tag>
                    ) : entry.kind === 'VOID' || !/^[0-9a-f-]{36}$/.test(entry.id) ? null : (
                      <Button size="small" type="text" danger onClick={() => setVoiding(entry)}>
                        Hủy
                      </Button>
                    ),
                },
              ]
            : []),
        ]}
      />
      {voiding && <VoidEntryModal customerId={Number(customerId)} entry={voiding} onClose={() => setVoiding(null)} />}
      {kind && (
        <BottleForm
          key={kind}
          kind={kind}
          ledger={data}
          record={(input) => bottleLedgerApi.create(Number(customerId), input)}
          onClose={() => setKind(undefined)}
        />
      )}
    </>
  )
}
