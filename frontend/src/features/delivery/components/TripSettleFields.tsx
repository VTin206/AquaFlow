import { Form, InputNumber } from 'antd'
import { TextArea } from '@/shared/components/TextArea'
import { currency } from '@/shared/utils/format'
import type { SettlementInput } from '../deliveryApi'
import { AmountInput } from './AmountInput'

export type ExpectedHandover = { cash: number; bottles: number; deposit: number }

type Field = keyof Pick<
  SettlementInput,
  'cashReported' | 'cashConfirmed' | 'bottlesExpected' | 'bottlesConfirmed' | 'depositReported' | 'depositConfirmed'
>
type Row = { label: string; key: keyof ExpectedHandover; reported: Field; confirmed: Field; money: boolean }

const ROWS: Row[] = [
  { label: 'Tiền mặt', key: 'cash', reported: 'cashReported', confirmed: 'cashConfirmed', money: true },
  { label: 'Vỏ bình', key: 'bottles', reported: 'bottlesExpected', confirmed: 'bottlesConfirmed', money: false },
  { label: 'Cọc vỏ', key: 'deposit', reported: 'depositReported', confirmed: 'depositConfirmed', money: true },
]
const amount = (value: number, money: boolean) => (money ? currency(value) : `${value} vỏ`)

/**
 * Bảng đối soát: mỗi dòng một khoản, số phải nộp bên trái, số thực nhận bên phải; lệch thì hiện ngay và bắt ghi lý do.
 * `counting`: số phải nộp còn đổi theo các đơn đang nhập, ô thực nhận để trống cho người đếm điền, khoản bằng 0 thì ẩn.
 * `alwaysBottles`: chuyến có khách không có sổ vỏ, vỏ mang về có thể nhiều hơn số phải nộp nên luôn đếm.
 */
export function TripSettleFields({
  expected,
  counting = false,
  alwaysBottles = false,
}: {
  expected?: ExpectedHandover
  counting?: boolean
  alwaysBottles?: boolean
}) {
  const form = Form.useFormInstance<SettlementInput>()
  const values = Form.useWatch([], form) as Partial<SettlementInput> | undefined
  const rows = ROWS.filter(
    (row) => (!counting && row.key !== 'deposit') || (alwaysBottles && row.key === 'bottles') || (expected?.[row.key] ?? 0) > 0,
  )
  const reported = (row: Row) => expected?.[row.key] ?? values?.[row.reported] ?? 0
  // Chưa đếm thì chưa gọi là thiếu.
  const difference = (row: Row) => (counting && values?.[row.confirmed] == null ? 0 : (values?.[row.confirmed] ?? 0) - reported(row))
  const mismatched = rows.some((row) => difference(row) !== 0)

  const input = (row: Row, field: Field, label: string) => (
    <Form.Item name={field} noStyle rules={[{ required: true, message: `Nhập ${label.toLowerCase()}.` }]}>
      <AmountInput
        money={row.money}
        aria-label={label}
        // Số nhận thường bằng số báo: gõ một ô là đủ, chỉ sửa ô bên phải khi thiếu hoặc thừa.
        onChange={(value) => {
          if (field === row.reported && !form.isFieldTouched(row.confirmed)) form.setFieldValue(row.confirmed, value)
        }}
      />
    </Form.Item>
  )

  return (
    <>
      <div className="af-settle">
        <span />
        <span className="af-settle-head">Phải nộp</span>
        <span className="af-settle-head">Thực nhận</span>
        {rows.map((row) => {
          const gap = difference(row)
          return (
            <div key={row.label} className="af-settle-row">
              <span>{row.label}</span>
              {expected ? (
                <>
                  <strong>{amount(reported(row), row.money)}</strong>
                  {!counting && (
                    <Form.Item name={row.reported} hidden noStyle>
                      <InputNumber />
                    </Form.Item>
                  )}
                </>
              ) : (
                input(row, row.reported, `${row.label} phải nộp`)
              )}
              {input(row, row.confirmed, `${row.label} thực nhận`)}
              {gap !== 0 && (
                <small role="status" className="af-text-danger">
                  {gap < 0 ? 'Thiếu' : 'Thừa'} {amount(Math.abs(gap), row.money)}
                </small>
              )}
            </div>
          )
        })}
      </div>
      <Form.Item
        name="note"
        label={mismatched ? 'Lý do chênh lệch' : 'Ghi chú'}
        rules={[{ required: mismatched, whitespace: mismatched, message: 'Ghi lý do thiếu hoặc thừa.' }]}
      >
        <TextArea maxLength={2000} autoSize={{ minRows: 1, maxRows: 4 }} />
      </Form.Item>
    </>
  )
}
