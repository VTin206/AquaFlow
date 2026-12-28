import { useEffect, useRef, useState } from 'react'
import { useQueries } from '@tanstack/react-query'
import { AutoComplete, Form, Input, Modal, Segmented, Select, Skeleton } from 'antd'
import { useAuth } from '@/features/auth/useAuth'
import { QueryError } from '@/shared/components/QueryError'
import { currency } from '@/shared/utils/format'
import { modalWidth } from '@/shared/utils/modal'
import { depositShortfall, type DepositLine } from '../bottleDeposit'
import type { DeliveryStop, DeliveryTrip, TripCollections } from '../deliveryApi'
import { deliveryBottleApi } from '../deliveryBottleApi'
import { stopInput, type StopValues } from '../finishStop'
import { FinishTripError, handoverTotals, type FinishTripInput, type TripProgress } from '../finishTrip'
import { AmountInput } from './AmountInput'
import { FAILURE_REASONS } from './deliveryActionConstants'
import { TripSettleFields } from './TripSettleFields'

type Lines = Record<number, DepositLine[]>
type Values = {
  rows: Record<string, StopValues>
  cashConfirmed?: number
  bottlesConfirmed?: number
  depositConfirmed?: number
  note?: string
}
type Props = {
  trip: DeliveryTrip
  collections: TripCollections
  loading: boolean
  onClose: () => void
  onSubmit: (input: FinishTripInput) => Promise<void>
}

const isOpen = (stop: DeliveryStop) => stop.orderStatus === 'OUT_FOR_DELIVERY' && !stop.latestAttempt
const left = (line: DepositLine) => line.given - line.returned

/** Chuyến về: ghi kết quả, tiền và vỏ của mọi đơn rồi đối soát trong một cửa sổ. */
export function TripReturnModal(props: Props) {
  const { user } = useAuth()
  const { trip, loading, onClose } = props
  const [form] = Form.useForm<Values>()
  const bottles = useQueries({
    queries: trip.orders.map((stop) => ({
      queryKey: ['live', 'delivery-bottles', user?.email, stop.id],
      queryFn: () => deliveryBottleApi.get(stop.id),
    })),
  })
  const failed = bottles.find((query) => query.isError && !query.data)
  const ready = bottles.every((query) => query.data)
  // Khách vãng lai không có sổ vỏ nên không ghi vỏ và cọc theo khách được.
  const lines: Lines = Object.fromEntries(
    trip.orders.map((stop, index) => {
      const data = bottles[index].data
      return [stop.id, data?.tracked && data.linkedCustomer ? data.lines : []]
    }),
  )
  const guestBottles = bottles.some(({ data }) => data?.tracked && !data.linkedCustomer && data.lines.length > 0)
  return (
    <Modal
      open
      centered
      width={modalWidth.large}
      title={`Chuyến về · #${trip.id}`}
      okText="Hoàn tất chuyến"
      cancelText="Đóng"
      confirmLoading={loading}
      closable={!loading}
      mask={{ closable: false }}
      cancelButtonProps={{ disabled: loading }}
      okButtonProps={{ disabled: !ready }}
      onCancel={onClose}
      onOk={() => form.submit()}
    >
      {failed ? (
        <QueryError error={failed.error} onRetry={failed.refetch} />
      ) : ready ? (
        <TripReturnForm {...props} form={form} lines={lines} guestBottles={guestBottles} />
      ) : (
        <Skeleton active />
      )}
    </Modal>
  )
}

function TripReturnForm({
  trip,
  collections,
  loading,
  onSubmit,
  form,
  lines: liveLines,
  guestBottles,
}: Props & { form: ReturnType<typeof Form.useForm<Values>>[0]; lines: Lines; guestBottles: boolean }) {
  // Giữ nguyên danh sách đơn và số vỏ lúc mở: ghi dở rồi lỗi thì các dòng không đổi chỗ, chỉ khóa phần đã ghi.
  const [opened] = useState(() => ({
    ids: trip.orders.filter(isOpen).map((stop) => stop.id),
    lines: liveLines,
    receipts: collections.receipts.map((receipt) => receipt.id),
  }))
  const [progress, setProgress] = useState<TripProgress>({})
  const [errors, setErrors] = useState<Record<number, string>>({})
  const dueOf = (stop: DeliveryStop) => collections.balances.find((item) => item.orderId === stop.orderId)?.due ?? 0
  const [initialValues] = useState<Values>(() => ({
    rows: Object.fromEntries(
      trip.orders.filter(isOpen).map((stop) => [
        stop.id,
        {
          outcome: 'SUCCESS',
          recipientName: stop.recipientName ?? undefined,
          amount: dueOf(stop),
          method: 'CASH',
          bottles: Object.fromEntries(liveLines[stop.id].map((line) => [line.bottleTypeId, left(line)])),
        } satisfies StopValues,
      ]),
    ),
  }))
  const values = (Form.useWatch([], form) as Values | undefined) ?? initialValues
  const requests = useRef<Record<string, string>>({})

  const openStops = trip.orders.filter((stop) => opened.ids.includes(stop.id))
  const depositOf = (stop: DeliveryStop, row?: StopValues) => depositShortfall(opened.lines[stop.id], row?.bottles).total
  const entries = (rows: Values['rows'], requestId: (payload: string) => string): FinishTripInput['stops'] =>
    openStops.map((stop) => {
      // Form chỉ trả về ô đang hiện; tên người nhận có sẵn trên đơn không có ô nên lấy từ giá trị ban đầu.
      const row = { ...initialValues.rows[stop.id], ...rows?.[stop.id] }
      const sent = progress[stop.id]?.includes('collection')
      return {
        stop,
        input: stopInput(row, {
          delivered: false,
          due: sent ? Infinity : dueOf(stop),
          deposit: depositOf(stop, row),
          bottleTypeIds: opened.lines[stop.id].map((line) => line.bottleTypeId),
          requestId: (payload) => requestId(`${stop.id}:${payload}`),
        }),
      }
    })
  const expected = handoverTotals(
    collections,
    entries(values.rows, () => ''),
    progress,
  )

  // Báo lỗi ở đơn nằm ngoài khung cuộn thì đưa đơn đó vào tầm nhìn.
  const list = useRef<HTMLUListElement>(null)
  useEffect(() => {
    if (Object.keys(errors).length) list.current?.querySelector('[role="alert"]')?.scrollIntoView({ block: 'nearest' })
  }, [errors])

  const submit = async (input: Values) => {
    setErrors({})
    try {
      await onSubmit({
        stops: entries(input.rows, (payload) => (requests.current[payload] ??= crypto.randomUUID())),
        expected,
        // Khoản không phải nộp thì không có ô đếm.
        received: {
          cash: expected.cash ? (input.cashConfirmed ?? 0) : 0,
          bottles: expected.bottles || guestBottles ? (input.bottlesConfirmed ?? 0) : 0,
          deposit: expected.deposit ? (input.depositConfirmed ?? 0) : 0,
        },
        note: input.note,
        knownReceipts: opened.receipts,
        progress,
      })
    } catch (error) {
      if (!(error instanceof FinishTripError)) return
      setProgress(error.progress)
      setErrors(error.failed)
    }
  }

  return (
    <Form
      form={form}
      layout="vertical"
      disabled={loading}
      initialValues={initialValues}
      scrollToFirstError
      onFinish={submit}
      onValuesChange={(changed: Partial<Values>, all) => {
        // Đổi số vỏ thì cọc phải thu đổi theo.
        for (const [id, row] of Object.entries(changed.rows ?? {})) {
          const stop = openStops.find((item) => String(item.id) === id)
          if (row.bottles && stop) form.setFieldValue(['rows', id, 'deposit'], depositOf(stop, all.rows[id]))
        }
      }}
    >
      <div className="af-trip-return-row af-trip-return-head">
        <span>Đơn</span>
        <span>Kết quả</span>
        <span>Tiền thu</span>
        <span>Vỏ trả</span>
      </div>
      <ul className="af-trip-return" ref={list}>
        {trip.orders.map((stop) =>
          opened.ids.includes(stop.id) ? (
            <OpenRow
              key={stop.id}
              stop={stop}
              row={values.rows?.[stop.id]}
              due={dueOf(stop)}
              deposit={depositOf(stop, values.rows?.[stop.id])}
              lines={opened.lines[stop.id]}
              done={progress[stop.id] ?? []}
              error={errors[stop.id]}
              loading={loading}
            />
          ) : (
            <RecordedRow key={stop.id} stop={stop} collections={collections} lines={liveLines[stop.id]} due={dueOf(stop)} />
          ),
        )}
      </ul>
      <div className="af-trip-return-settle">
        <TripSettleFields expected={expected} counting alwaysBottles={guestBottles} />
      </div>
    </Form>
  )
}

function OrderCell({ stop }: { stop: DeliveryStop }) {
  return (
    <div className="af-cell-stack">
      <strong>{stop.recipientName || 'Khách hàng'}</strong>
      <small>{stop.orderCode}</small>
    </div>
  )
}

function OpenRow({
  stop,
  row,
  due,
  deposit,
  lines,
  done,
  error,
  loading,
}: {
  stop: DeliveryStop
  row?: StopValues
  due: number
  deposit: number
  lines: DepositLine[]
  done: string[]
  error?: string
  loading: boolean
}) {
  const id = String(stop.id)
  const succeeded = row?.outcome !== 'FAILED'
  const paid = done.includes('collection')
  const owed = due - (row?.amount ?? 0)
  const name = stop.orderCode
  return (
    <li className="af-trip-return-row">
      <div className="af-trip-return-order">
        <OrderCell stop={stop} />
        {succeeded && !stop.recipientName && (
          <Form.Item name={['rows', id, 'recipientName']} rules={[{ required: true, whitespace: true, message: 'Nhập tên người nhận.' }]}>
            <Input maxLength={150} placeholder="Người nhận" aria-label={`${name}: người nhận`} disabled={loading || done.includes('result')} />
          </Form.Item>
        )}
      </div>
      <Form.Item name={['rows', id, 'outcome']}>
        <Segmented
          block
          aria-label={`${name}: kết quả`}
          disabled={loading || done.includes('result')}
          options={[
            { value: 'SUCCESS', label: 'Đã giao' },
            { value: 'FAILED', label: 'Thất bại' },
          ]}
        />
      </Form.Item>
      {!succeeded ? (
        <Form.Item
          className="af-trip-return-reason"
          name={['rows', id, 'failureReason']}
          rules={[{ required: true, whitespace: true, message: 'Chọn hoặc nhập lý do.' }]}
        >
          <AutoComplete
            options={FAILURE_REASONS.map((value) => ({ value }))}
            maxLength={2000}
            placeholder="Lý do thất bại"
            aria-label={`${name}: lý do thất bại`}
            disabled={loading || done.includes('result')}
          />
        </Form.Item>
      ) : (
        <>
          <div className="af-trip-return-money">
            {due > 0 || deposit > 0 || paid ? (
              <>
                <div>
                  {(due > 0 || paid) && (
                    <Form.Item
                      name={['rows', id, 'amount']}
                      rules={paid ? [] : [{ type: 'number', max: due, message: `Tối đa ${currency(due)}.` }]}
                    >
                      <AmountInput money aria-label={`${name}: tiền thu`} disabled={loading || paid} />
                    </Form.Item>
                  )}
                  {deposit > 0 && (
                    <Form.Item
                      name={['rows', id, 'deposit']}
                      rules={paid ? [] : [{ type: 'number', max: deposit, message: `Tối đa ${currency(deposit)}.` }]}
                    >
                      <AmountInput money prefix="Cọc" aria-label={`${name}: cọc vỏ`} disabled={loading || paid} />
                    </Form.Item>
                  )}
                  {!paid && due > 0 && owed > 0 && <small className="af-text-danger">Còn nợ {currency(owed)}</small>}
                </div>
                <Form.Item name={['rows', id, 'method']}>
                  <Select
                    aria-label={`${name}: cách trả`}
                    disabled={loading || paid}
                    options={[
                      { value: 'CASH', label: 'Tiền mặt' },
                      { value: 'BANK_TRANSFER', label: 'Chuyển khoản' },
                    ]}
                  />
                </Form.Item>
              </>
            ) : (
              <span className="af-text-muted">Đã trả đủ</span>
            )}
          </div>
          <div className="af-trip-return-bottles">
            {lines.length
              ? lines.map((line) => (
                  <Form.Item
                    key={line.bottleTypeId}
                    name={['rows', id, 'bottles', String(line.bottleTypeId)]}
                    label={lines.length > 1 ? line.name : undefined}
                    required={false}
                    rules={[
                      { required: true, message: 'Không có thì ghi 0.' },
                      { type: 'number', max: left(line), message: `Tối đa ${left(line)} vỏ.` },
                    ]}
                  >
                    <AmountInput
                      money={false}
                      suffix={`/ ${left(line)} vỏ`}
                      aria-label={`${name}: ${line.name}`}
                      disabled={loading || done.includes('bottles')}
                    />
                  </Form.Item>
                ))
              : null}
          </div>
        </>
      )}
      {error && (
        <small role="alert" className="af-text-danger af-trip-return-error">
          {error}
        </small>
      )}
    </li>
  )
}

/** Đơn đã ghi từ trước: chỉ xem, không ghi lại. */
function RecordedRow({
  stop,
  collections,
  lines,
  due,
}: {
  stop: DeliveryStop
  collections: TripCollections
  lines: DepositLine[]
  due: number
}) {
  const delivered = stop.latestAttempt?.outcome === 'SUCCESS'
  const receipts = collections.receipts.filter((receipt) => receipt.orderId === stop.orderId)
  const amount = receipts.reduce((sum, receipt) => sum + receipt.amount, 0)
  const deposit = receipts.reduce((sum, receipt) => sum + (receipt.depositAmount ?? 0), 0)
  return (
    <li className="af-trip-return-row">
      <OrderCell stop={stop} />
      <span className={delivered ? undefined : 'af-text-danger'}>{delivered ? 'Đã giao' : 'Thất bại'}</span>
      {delivered ? (
        <>
          <div className="af-cell-stack">
            <span>{amount > 0 ? currency(amount) : due > 0 ? 'Chưa thu' : 'Đã trả đủ'}</span>
            {deposit > 0 && <small>Cọc {currency(deposit)}</small>}
            {due > 0 && <small className="af-text-danger">Còn nợ {currency(due)}</small>}
          </div>
          <div className="af-cell-stack">
            {lines.map((line) => (
              <span key={line.bottleTypeId}>
                {line.name}: {line.returned}/{line.given} vỏ
              </span>
            ))}
          </div>
        </>
      ) : (
        <span className="af-trip-return-reason">{stop.latestAttempt?.failureReason ?? ''}</span>
      )}
    </li>
  )
}
