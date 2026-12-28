import { Form, Input, InputNumber, Modal } from 'antd'
import { WardSelect } from '@/shared/address/WardSelect'
import { hasWard } from '../chatDraft'
import { phoneRules } from '../customerAccountApi'
import type { OrderDraft } from '../messageOrderApi'
import { SavedAddressPicker } from '../SavedAddressPicker'

export type DetailsPart = 'address' | 'recipient'
type Details = Pick<OrderDraft, 'recipientName' | 'recipientPhone' | 'deliveryAddress' | 'deliveryArea' | 'note' | 'stairFloor'>

type Props = { part: DetailsPart; draft: OrderDraft; onClose: () => void; onSave: (details: Partial<Details>) => void }

/** Sửa nơi giao hoặc người nhận của đơn nháp. Chọn trong sổ địa chỉ thì lấy cả người nhận đã lưu cùng địa chỉ. */
export function DraftDetailsModal({ part, draft, onClose, onSave }: Props) {
  const [form] = Form.useForm<Details>()
  const address = Form.useWatch('deliveryAddress', form)
  const area = Form.useWatch('deliveryArea', form)
  return (
    <Modal
      open
      centered
      width={480}
      title={part === 'address' ? 'Giao đến' : 'Người nhận'}
      okText="Xong"
      cancelText="Đóng"
      onCancel={onClose}
      onOk={form.submit}
    >
      <Form
        form={form}
        layout="vertical"
        requiredMark={false}
        initialValues={{
          recipientName: draft.recipientName ?? '',
          recipientPhone: draft.recipientPhone ?? '',
          deliveryAddress: draft.deliveryAddress ?? '',
          deliveryArea: hasWard(draft.deliveryArea) ? draft.deliveryArea : '',
          stairFloor: draft.stairFloor ?? 0,
          note: draft.note ?? '',
        }}
        // Lấy cả các ô không hiện (người nhận đi theo địa chỉ đã lưu).
        onFinish={() => onSave(form.getFieldsValue(true))}
      >
        {part === 'address' ? (
          <>
            <SavedAddressPicker
              current={{ address: address ?? '', area: area ?? '' }}
              onSelect={(saved) =>
                form.setFieldsValue({
                  recipientName: saved.recipientName,
                  recipientPhone: saved.recipientPhone,
                  deliveryAddress: saved.addressLine,
                  deliveryArea: hasWard(saved.area) ? saved.area : '',
                })
              }
            />
            <Form.Item name="deliveryArea" label="Phường/Xã" rules={[{ required: true, message: 'Chọn phường/xã giao hàng.' }]}>
              <WardSelect />
            </Form.Item>
            <Form.Item
              name="deliveryAddress"
              label="Địa chỉ giao"
              rules={[{ required: true, whitespace: true, message: 'Nhập địa chỉ giao.' }]}
            >
              <Input autoComplete="street-address" maxLength={255} placeholder="Số nhà, tên đường, tòa nhà" />
            </Form.Item>
            <Form.Item
              name="stairFloor"
              label="Số tầng đi thang bộ"
              tooltip="Nhập 0 nếu giao tầng trệt hoặc có thang máy."
              rules={[{ required: true, message: 'Nhập số tầng.' }]}
            >
              <InputNumber min={0} max={30} precision={0} />
            </Form.Item>
            <Form.Item name="note" label="Ghi chú">
              <Input maxLength={500} />
            </Form.Item>
          </>
        ) : (
          <>
            <Form.Item
              name="recipientName"
              label="Tên người nhận"
              rules={[{ required: true, whitespace: true, message: 'Nhập tên người nhận.' }]}
            >
              <Input autoComplete="name" maxLength={150} />
            </Form.Item>
            <Form.Item name="recipientPhone" label="Số điện thoại" rules={phoneRules}>
              <Input inputMode="tel" autoComplete="tel" />
            </Form.Item>
          </>
        )}
      </Form>
    </Modal>
  )
}
