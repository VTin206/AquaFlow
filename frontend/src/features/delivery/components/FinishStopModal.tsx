import { useEffect, useRef } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Form, Input, Modal, Segmented, Skeleton, Tag } from 'antd'
import { useAuth } from '@/features/auth/useAuth'
import { KeepHeight } from '@/shared/components/KeepHeight'
import { QueryError } from '@/shared/components/QueryError'
import { TextArea } from '@/shared/components/TextArea'
import { currency } from '@/shared/utils/format'
import { modalWidth } from '@/shared/utils/modal'
import { depositShortfall } from '../bottleDeposit'
import type { DeliveryStop, ResultInput, TripCollections } from '../deliveryApi'
import { deliveryBottleApi } from '../deliveryBottleApi'
import type { FinishStopInput } from '../finishStop'
import { AmountInput } from './AmountInput'
import { FAILURE_REASONS } from './deliveryActionConstants'

type Values = ResultInput & {
  amount?: number
  method: 'CASH' | 'BANK_TRANSFER'
  deposit?: number
  bottles?: Record<string, number | undefined>
}

/** Một cửa sổ cho cả điểm giao: kết quả, tiền và vỏ. Điểm đã giao rồi thì chỉ còn phần tiền và vỏ chưa thu. */
export function FinishStopModal({
  stop,
  collections,
  loading,
  onClose,
  onSubmit,
}: {
  stop: DeliveryStop
  collections: TripCollections
  loading: boolean
  onClose: () => void
  onSubmit: (input: FinishStopInput) => Promise<void>
}) {
  const { user } = useAuth()
  const [form] = Form.useForm<Values>()
  const delivered = stop.latestAttempt?.outcome === 'SUCCESS'
  const outcome = Form.useWatch('outcome', form) ?? 'SUCCESS'
  const reason = Form.useWatch('failureReason', form)
  const entering = Form.useWatch('bottles', form)
  const amount = Form.useWatch('amount', form) ?? 0
  const depositPaid = Form.useWatch('deposit', form) ?? 0
  const succeeded = delivered || outcome === 'SUCCESS'
  const bottles = useQuery({
    queryKey: ['live', 'delivery-bottles', user?.email, stop.id],
    queryFn: () => deliveryBottleApi.get(stop.id),
  })
  // Mã yêu cầu giữ nguyên khi gửi lại đúng số đã nhập, để mất mạng giữa chừng không ghi hai lần.
  const requests = useRef<Record<string, string>>({})
  const requestId = (payload: string) => (requests.current[payload] ??= crypto.randomUUID())

  const due = collections.balances.find((item) => item.orderId === stop.orderId)?.due ?? 0
  // Khách vãng lai không có sổ vỏ nên không ghi vỏ và cọc theo khách được.
  const lines = bottles.data?.tracked && bottles.data.linkedCustomer ? bottles.data.lines : []
  const openLines = lines.filter((line) => line.returned < line.given)
  const counted = delivered || openLines.every((line) => typeof entering?.[line.bottleTypeId] === 'number')
  const depositTaken = collections.receipts
    .filter((receipt) => receipt.orderId === stop.orderId)
    .reduce((sum, receipt) => sum + (receipt.depositAmount ?? 0), 0)
  const deposit = counted ? Math.max(0, depositShortfall(lines, entering).total - depositTaken) : 0
  const nothingLeft = delivered && !!bottles.data && due <= 0 && deposit <= 0 && !openLines.length

  // Số phải thu đổi theo dữ liệu mới và số vỏ đang nhập: điền sẵn, trừ khi đã tự sửa.
  useEffect(() => {
    if (!form.isFieldTouched('amount')) form.setFieldValue('amount', due)
  }, [due, form])
  useEffect(() => {
    if (!form.isFieldTouched('deposit')) form.setFieldValue('deposit', deposit)
  }, [deposit, form])

  const submit = async (values: Values) => {
    if (!succeeded) {
      await onSubmit({ result: { outcome: 'FAILED', failureReason: values.failureReason, note: values.note } })
      return
    }
    const returned = openLines
      .map((line) => ({ bottleTypeId: line.bottleTypeId, quantity: values.bottles?.[line.bottleTypeId] ?? 0 }))
      .filter((line) => line.quantity > 0)
    const money = {
      amount: due > 0 ? (values.amount ?? 0) : 0,
      depositAmount: deposit > 0 ? (values.deposit ?? 0) : 0,
      method: values.method,
      bottlesReturned: 0,
    }
    const input: FinishStopInput = {
      result: delivered ? undefined : { outcome: 'SUCCESS', recipientName: values.recipientName, note: values.note },
      bottles: returned.length ? { requestId: requestId(`bottles:${JSON.stringify(returned)}`), lines: returned } : undefined,
      collection: money.amount + money.depositAmount > 0 ? { ...money, requestId: requestId(`money:${JSON.stringify(money)}`) } : undefined,
    }
    if (!input.result && !input.bottles && !input.collection) {
      onClose()
      return
    }
    await onSubmit(input)
  }

  return (
    <Modal
      open
      centered
      width={modalWidth.small}
      title={`${delivered ? 'Thu tiền và vỏ' : 'Ghi kết quả'} · ${stop.orderCode}`}
      okText="Lưu"
      cancelText="Đóng"
      confirmLoading={loading}
      closable={!loading}
      mask={{ closable: !loading }}
      cancelButtonProps={{ disabled: loading }}
      okButtonProps={{ disabled: nothingLeft || (succeeded && !bottles.data) }}
      onCancel={onClose}
      onOk={() => form.submit()}
    >
      <Form
        form={form}
        layout="vertical"
        disabled={loading}
        initialValues={{ outcome: 'SUCCESS', recipientName: stop.recipientName ?? undefined, amount: due, method: 'CASH' }}
        onFinish={submit}
      >
        <KeepHeight>
          {!delivered && (
            <Form.Item name="outcome" label="Kết quả">
              <Segmented
                block
                options={[
                  { value: 'SUCCESS', label: 'Giao thành công' },
                  { value: 'FAILED', label: 'Giao thất bại' },
                ]}
              />
            </Form.Item>
          )}
          {!delivered && succeeded && (
            <Form.Item
              name="recipientName"
              label="Người nhận thực tế"
              rules={[{ required: true, whitespace: true, message: 'Nhập tên người nhận.' }]}
            >
              <Input maxLength={150} />
            </Form.Item>
          )}
          {!succeeded && (
            <>
              <div className="af-reason-picks" role="group" aria-label="Chọn nhanh lý do">
                {FAILURE_REASONS.map((pick) => (
                  <Tag.CheckableTag key={pick} checked={reason === pick} onChange={() => form.setFieldValue('failureReason', pick)}>
                    {pick}
                  </Tag.CheckableTag>
                ))}
              </div>
              <Form.Item
                name="failureReason"
                label="Lý do thất bại"
                rules={[{ required: true, whitespace: true, message: 'Chọn hoặc nhập lý do giao thất bại.' }]}
              >
                <TextArea maxLength={2000} />
              </Form.Item>
            </>
          )}
          {succeeded && bottles.isError && !bottles.data && <QueryError error={bottles.error} onRetry={bottles.refetch} />}
          {succeeded && bottles.isPending && <Skeleton active title={false} paragraph={{ rows: 2 }} />}
          {succeeded && bottles.data && (due > 0 || openLines.length > 0 || deposit > 0) && (
            <div className="af-settle af-settle-collect">
              <span />
              <span className="af-settle-head">Phải thu</span>
              <span className="af-settle-head">Thực thu</span>
              {due > 0 && (
                <div className="af-settle-row">
                  <span>Tiền hàng</span>
                  <strong>{currency(due)}</strong>
                  <Form.Item name="amount" rules={[{ type: 'number', max: due, message: `Tối đa ${currency(due)}.` }]}>
                    <AmountInput money aria-label="Tiền hàng thực thu" />
                  </Form.Item>
                </div>
              )}
              {openLines.map((line) => {
                const left = line.given - line.returned
                return (
                  <div key={line.bottleTypeId} className="af-settle-row">
                    <span>{line.name}</span>
                    <strong>{left} vỏ</strong>
                    <Form.Item
                      name={['bottles', String(line.bottleTypeId)]}
                      rules={[
                        { required: !delivered, message: 'Nhập số vỏ, không có thì ghi 0.' },
                        { type: 'number', max: left, message: `Tối đa ${left} vỏ.` },
                      ]}
                    >
                      <AmountInput money={false} aria-label={`${line.name} thực thu`} />
                    </Form.Item>
                  </div>
                )
              })}
              {deposit > 0 && (
                <div className="af-settle-row">
                  <span>Cọc vỏ thiếu</span>
                  <strong>{currency(deposit)}</strong>
                  <Form.Item name="deposit" rules={[{ type: 'number', max: deposit, message: `Tối đa ${currency(deposit)}.` }]}>
                    <AmountInput money aria-label="Cọc vỏ thực thu" />
                  </Form.Item>
                </div>
              )}
            </div>
          )}
          {nothingLeft && <p>Đơn này đã thu đủ.</p>}
          {succeeded && ((due > 0 && amount > 0) || (deposit > 0 && depositPaid > 0)) && (
            <Form.Item name="method" label="Khách trả bằng">
              <Segmented
                block
                options={[
                  { value: 'CASH', label: 'Tiền mặt' },
                  { value: 'BANK_TRANSFER', label: 'Chuyển khoản' },
                ]}
              />
            </Form.Item>
          )}
          {!delivered && (
            <Form.Item name="note" label="Ghi chú">
              <TextArea maxLength={1000} autoSize={{ minRows: 1, maxRows: 4 }} />
            </Form.Item>
          )}
        </KeepHeight>
      </Form>
    </Modal>
  )
}
