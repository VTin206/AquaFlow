import { useEffect, useRef, useState } from 'react'
import { Alert, App, AutoComplete, Button, Col, DatePicker, Form, Input, InputNumber, Modal, Row, Segmented, Select } from 'antd'
import dayjs, { type Dayjs } from 'dayjs'
import { Pencil, Plus, RotateCcw, Trash2 } from 'lucide-react'
import { can } from '@/features/auth/permissions'
import { useStaff } from '@/features/auth/useStaff'
import { useMutation } from '@tanstack/react-query'
import { customerCode, type Customer } from '@/features/customers/types'
import { useCustomer, useCustomerSearch } from '@/features/customers/useCustomers'
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue'
import { KeepHeight } from '@/shared/components/KeepHeight'
import { QueryError } from '@/shared/components/QueryError'
import { useConfirmDiscard } from '@/shared/hooks/useConfirmDiscard'
import { focusNextOnEnter } from '@/shared/utils/forms'
import { currency } from '@/shared/utils/format'
import { phoneDigits } from '@/shared/utils/search'
import { manualIntakeValues, previewManualOrder } from '../manualOrderIntake'
import { useOrderList } from '../orderData'
import {
  addQuickLine,
  bestSellers,
  contactSuggestions,
  intakeValuesOf,
  lastOrderOf,
  samePhone,
  shortProductName,
  type IntakeLine,
  type IntakeValues,
} from '../orderIntake'
import { orderedAtOf, walkInName, type Order } from '../types'
import {
  useIntakeAddresses,
  useIntakeDeliveryFee,
  useIntakeProducts,
  useSaveOrderEdit,
  useSubmitIntake,
  type IntakeAddress,
  type IntakeProduct,
} from '../useOrderIntake'
import type { LiveOrder } from '@/features/live/orderApi'
import { FormSection } from '@/shared/components/FormSection'
import { ModalTotalFooter } from '@/shared/components/ModalTotalFooter'
import { modalScrollBody, modalWidth } from '@/shared/utils/modal'
import { WardSelect } from '@/shared/address/WardSelect'
import { TextArea } from '@/shared/components/TextArea'
import { DELIVERY_SLOTS, slotStarted, slotText, withWindowEnd } from '@/shared/utils/deliveryWindow'

type OrderIntakeModalProps = {
  onClose: () => void
  /** Đơn vừa tạo, để trang gọi mở chi tiết. */
  onCreated?: (id: string) => void
  /** Tạo đơn từ hồ sơ khách. */
  defaultCustomer?: Customer
  /** Sửa đơn chưa chuẩn bị hàng: điền sẵn đơn, khóa kênh và hình thức nhận, lưu đè thay vì tạo mới. */
  editing?: LiveOrder
}

const QUICK_PRODUCTS = 4

const priceAndStock = (product: IntakeProduct) =>
  `${currency(product.price)}${product.available === undefined ? '' : ` · còn ${product.available}`}`

/** Nhận đơn bắt đầu từ số điện thoại: khách quen tự điền thông tin và đặt lại đơn trước chỉ với một lần bấm. */
export function OrderIntakeModal({ onClose, onCreated, defaultCustomer, editing }: OrderIntakeModalProps) {
  const { message } = App.useApp()
  const [form] = Form.useForm<IntakeValues>()
  const cancel = useConfirmDiscard(form, onClose)
  const { products, isPending: loadingProducts, error: productsError, refetch: refetchProducts } = useIntakeProducts()
  const { data: orders = [] } = useOrderList()
  const submit = useSubmitIntake()
  const saveEdit = useSaveOrderEdit()
  const staff = useStaff()
  const canPasteMessage = Boolean(staff && can(staff.role, 'createOrder')) && !editing
  const [showMessageInput, setShowMessageInput] = useState(false)
  const [pastedMessage, setPastedMessage] = useState('')
  const [previewWarnings, setPreviewWarnings] = useState<string[]>([])
  const [preservePastedContact, setPreservePastedContact] = useState(false)
  const submitLock = useRef(false)
  const preview = useMutation({ mutationFn: previewManualOrder })
  const saving = submit.isPending || saveEdit.isPending
  const busy = saving || preview.isPending

  // Khách theo số đang gõ; mở từ hồ sơ thì giữ đúng khách đó cho đến khi nhân viên đổi số.
  const [typedPhone, setTypedPhone] = useState(defaultCustomer?.phone ?? '')
  const [pinned, setPinned] = useState(defaultCustomer)
  const typed = typedPhone.trim()
  // Tìm khách ở BE theo tên/số đang gõ (từ 2 ký tự), chờ ngừng gõ rồi mới gửi.
  const searched = useDebouncedValue(typed.length >= 2 ? typed : '')
  const customersQuery = useCustomerSearch(searched)
  const customers = customersQuery.data?.customers ?? []
  // Khách mở từ hồ sơ: đọc lại để số đơn, công nợ, vỏ luôn mới nhất.
  const { data: pinnedFresh } = useCustomer(pinned?.id)
  const customer = pinned ? (pinnedFresh ?? pinned) : customers.find((item) => samePhone(item.phone, typedPhone))
  const { addresses, isError: addressesFailed, refetch: refetchAddresses } = useIntakeAddresses(customer)
  const lastOrder = lastOrderOf(orders, customer?.id, typedPhone)

  const method = Form.useWatch('method', form) ?? 'Giao tận nơi'
  const lines: IntakeLine[] = Form.useWatch('lines', form) ?? []
  const recipient = Form.useWatch('customer', form) ?? ''
  const address = Form.useWatch('address', form) ?? ''
  const area = Form.useWatch('area', form) ?? ''
  const stairFloor = Form.useWatch('stairFloor', form) ?? 0
  const delivery = method === 'Giao tận nơi'

  // Khách quen đã đủ tên và địa chỉ thì thu gọn thành một dòng; đổi khách tự thu gọn lại vì `editingFor` chỉ khớp khách đang sửa.
  const [editingFor, setEditingFor] = useState<string>()
  const contactCollapsed =
    !preservePastedContact &&
    Boolean(customer) &&
    editingFor !== customer?.id &&
    Boolean(recipient.trim()) &&
    (!delivery || Boolean(address.trim()))

  const productOf = (id?: string) => products.find((product) => product.id === id)
  const hasJugs = lines.some((line) => productOf(line?.productId)?.unit === 'Bình')
  const goods = lines.reduce((sum, line) => sum + (productOf(line?.productId)?.price ?? 0) * (line?.quantity ?? 0), 0)
  // Sửa đơn: BE tính lại phí theo số tầng đã lưu trong đơn, form không biết số tầng đó nên chỉ hiện tiền hàng.
  const showsFee = delivery && !editing
  const { fee, isError: feeFailed } = useIntakeDeliveryFee(lines, stairFloor, showsFee)
  // Giao tận nơi hoặc mua bình cần tên và số điện thoại để theo dõi vỏ; đơn quầy còn lại được phép vãng lai.
  const needsCustomer = delivery || hasJugs
  const quickProducts = bestSellers(orders)
    .map((id) => productOf(id))
    .filter((product) => product?.sellable)
    .slice(0, QUICK_PRODUCTS)

  const applyAddress = (saved: IntakeAddress) =>
    form.setFieldsValue({
      address: saved.line,
      area: saved.area ?? '',
      ...(saved.recipientName && { customer: saved.recipientName }),
      ...(saved.recipientPhone && { phone: saved.recipientPhone }),
    })

  // Tên và số không còn bắt buộc (chuyển sang tại quầy) thì bỏ lỗi đang hiện; số sai vẫn bị kiểm tra lại khi tạo đơn.
  useEffect(() => {
    if (!needsCustomer)
      form.setFields([
        { name: 'customer', errors: [] },
        { name: 'phone', errors: [] },
      ])
  }, [needsCustomer, form])

  // Đổi khách thì thay tên và bỏ địa chỉ của khách trước.
  const filledFor = useRef(defaultCustomer?.id)
  const addressFilledFor = useRef<string>(undefined)
  useEffect(() => {
    if (editing || customer?.id === filledFor.current) return
    const hadCustomer = filledFor.current !== undefined
    filledFor.current = customer?.id
    addressFilledFor.current = undefined
    if (!preservePastedContact && (customer || hadCustomer)) form.setFieldsValue({ customer: customer?.name ?? '', address: '', area: '' })
  })
  // Tự điền địa chỉ mặc định, mỗi khách một lần để không đè phần nhân viên đã sửa.
  useEffect(() => {
    if (editing || preservePastedContact || !delivery || !customer || !addresses || addressFilledFor.current === customer.id) return
    addressFilledFor.current = customer.id
    const saved = addresses.find((item) => item.isDefault)
    if (saved) applyAddress(saved)
  })

  // Số từng đặt đơn nhưng chưa có hồ sơ: điền từ đơn gần nhất vào ô còn trống, đổi số thì bỏ.
  const contactOrder = customer ? undefined : lastOrder
  const orderFilledFor = useRef<string>(undefined)
  useEffect(() => {
    if (editing) return
    const key = contactOrder && phoneDigits(contactOrder.phone)
    if (key === orderFilledFor.current) return
    const hadOrder = orderFilledFor.current !== undefined
    orderFilledFor.current = key
    if (preservePastedContact) return
    if (contactOrder) {
      const { customer: name, address: line, area: place } = form.getFieldsValue(['customer', 'address', 'area'])
      form.setFieldsValue({
        customer: name || (contactOrder.customer === walkInName ? '' : contactOrder.customer),
        address: line || contactOrder.address,
        area: place || (contactOrder.area ?? ''),
      })
    } else if (hadOrder && !customer) form.setFieldsValue({ customer: '', address: '', area: '' })
  })

  const reorder = (order: Order) => {
    const kept = order.lines.filter((line) => productOf(line.productId)?.sellable)
    const dropped = order.lines.filter((line) => !productOf(line.productId)?.sellable)
    addressFilledFor.current = customer?.id
    form.setFieldsValue({
      method: order.method,
      customer: order.customer,
      address: order.method === 'Giao tận nơi' ? order.address : '',
      area: order.area ?? '',
      lines: kept.length ? kept.map(({ productId, quantity }) => ({ productId, quantity })) : [{ quantity: 1 }],
    })
    if (dropped.length) message.warning(`Không còn bán được: ${dropped.map((line) => line.name).join(', ')}. Chọn sản phẩm thay thế.`)
    else message.success(`Đã điền theo đơn ${order.code ?? order.id}. Kiểm tra lại rồi tạo đơn.`)
  }

  const fillFromMessage = () => {
    const content = pastedMessage.trim()
    if (!content || busy || !canPasteMessage) return

    preview.mutate(content, {
      onSuccess: (result) => {
        const { values, warnings } = manualIntakeValues(result, products)
        setPreservePastedContact(true)
        if (values.phone) {
          setPinned(undefined)
          setTypedPhone(values.phone)
        }
        form.setFieldsValue(values)
        setPreviewWarnings(warnings)
        setShowMessageInput(false)
        message.success('Đã điền thông tin từ tin nhắn. Kiểm tra lại trước khi tạo đơn.')
      },
    })
  }

  const suggestions = !customer && typed.length >= 2 ? contactSuggestions(customers, orders, typed) : []
  const isNewPhone = !customer && !lastOrder && phoneDigits(typed).length >= 10
  const customerFacts = customer
    ? [
        customerCode(customer),
        `${customer.orders} đơn`,
        `đang giữ ${customer.bottlesHeld} vỏ`,
        ...(customer.debt > 0 ? [`còn nợ ${currency(customer.debt)}`] : []),
      ].join(' · ')
    : ''

  return (
    <Modal
      open
      title={editing ? `Sửa đơn ${editing.orderCode}` : 'Tiếp nhận đơn hàng'}
      width={modalWidth.large}
      styles={modalScrollBody}
      okText={editing ? 'Lưu thay đổi' : 'Tạo đơn chờ xác nhận'}
      cancelText="Hủy"
      okButtonProps={{ disabled: loadingProducts || Boolean(productsError) || preview.isPending }}
      confirmLoading={saving}
      onOk={() => form.submit()}
      onCancel={busy ? undefined : cancel}
      mask={{ closable: !busy }}
      footer={(_, { OkBtn, CancelBtn }) => (
        <ModalTotalFooter
          label={
            !showsFee
              ? 'Tiền hàng dự kiến'
              : fee === undefined
                ? `Tiền hàng · ${feeFailed ? 'chưa tính được phí giao' : 'chưa gồm phí giao'}`
                : `Tổng dự kiến · phí giao ${fee > 0 ? currency(fee) : 'miễn phí'}`
          }
          value={currency(goods + (showsFee ? (fee ?? 0) : 0))}
        >
          <CancelBtn />
          <OkBtn />
        </ModalTotalFooter>
      )}
    >
      {productsError ? (
        <QueryError error={productsError} onRetry={refetchProducts} />
      ) : (
        <Form<IntakeValues>
          name="order-intake"
          form={form}
          layout="vertical"
          disabled={busy}
          scrollToFirstError={{ block: 'center', focus: true }}
          onKeyDown={focusNextOnEnter}
          initialValues={
            editing
              ? intakeValuesOf(editing)
              : {
                  phone: defaultCustomer?.phone,
                  customer: defaultCustomer?.name,
                  method: 'Giao tận nơi',
                  channel: 'Điện thoại',
                  stairFloor: 0,
                  lines: [{ quantity: 1 }],
                }
          }
          // Lỗi nằm ở phần đang thu gọn thì mở ra để nhân viên thấy.
          onFinishFailed={() => setEditingFor(customer?.id)}
          onFinish={(values) => {
            if (busy || submitLock.current) return
            if (editing) {
              saveEdit.mutate(
                { id: editing.id, values },
                {
                  onSuccess: () => {
                    message.success(`Đã lưu đơn ${editing.orderCode}.`)
                    onClose()
                  },
                  onError: (error) => message.error(error.message),
                },
              )
              return
            }

            submitLock.current = true
            submit.mutate(
              { values, customerId: customer?.id },
              {
                onSuccess: ({ id, code }) => {
                  message.success(`Đã tạo đơn ${code}. Đơn đang chờ xác nhận.`)
                  onClose()
                  onCreated?.(id)
                },
                onError: (error) => message.error(error.message),
                onSettled: () => {
                  submitLock.current = false
                },
              },
            )
          }}
        >
          <KeepHeight>
            {canPasteMessage && (
              <FormSection title="Nhập từ tin nhắn">
                <div className="af-intake-message">
                  {!showMessageInput ? (
                    <Button onClick={() => setShowMessageInput(true)}>Dán tin nhắn</Button>
                  ) : (
                    <>
                      <Form.Item label="Tin nhắn đặt hàng" htmlFor="manual-order-message" style={{ marginBottom: 12 }}>
                        <TextArea
                          id="manual-order-message"
                          value={pastedMessage}
                          onChange={(event) => setPastedMessage(event.target.value)}
                          placeholder="Dán nội dung đặt hàng của khách"
                          maxLength={2000}
                          rows={3}
                        />
                      </Form.Item>
                      {preview.error && <Alert type="error" showIcon title={preview.error.message} style={{ marginBottom: 12 }} />}
                      <Button
                        type="primary"
                        loading={preview.isPending}
                        disabled={!pastedMessage.trim() || loadingProducts}
                        onClick={fillFromMessage}
                      >
                        Phân tích và điền form
                      </Button>
                    </>
                  )}
                  {previewWarnings.length > 0 && (
                    <Alert
                      type="warning"
                      showIcon
                      title="Cần kiểm tra trước khi tạo đơn"
                      description={
                        <ul>
                          {previewWarnings.map((warning, index) => (
                            <li key={index}>{warning}</li>
                          ))}
                        </ul>
                      }
                      style={{ marginTop: 12 }}
                    />
                  )}
                </div>
              </FormSection>
            )}
            {customersQuery.isError && (
              <Alert
                type="warning"
                style={{ marginBottom: 16 }}
                title="Không tải được hồ sơ khách hàng. Bạn vẫn có thể điền thông tin bên dưới."
                action={<Button onClick={() => void customersQuery.refetch()}>Thử lại</Button>}
              />
            )}
            <div className="af-form-columns">
              <div>
                <FormSection title="Khách hàng">
                  <Form.Item
                    name="phone"
                    label="Số điện thoại"
                    validateTrigger="onBlur"
                    rules={[
                      { required: needsCustomer, message: 'Nhập số điện thoại.' },
                      {
                        pattern: /^(0|\+84)[0-9]{9,10}$/,
                        transform: (value?: string) => value?.replace(/[\s().-]/g, ''),
                        message: 'Số điện thoại không hợp lệ.',
                      },
                    ]}
                  >
                    <AutoComplete
                      autoFocus
                      options={suggestions}
                      placeholder="Nhập số điện thoại hoặc tên để tìm khách quen"
                      onChange={(value: string) => {
                        setPreservePastedContact(false)
                        setTypedPhone(value ?? '')
                        setPinned(undefined)
                        // Đang gõ dở thì chưa báo lỗi; rời ô hoặc tạo đơn mới kiểm tra.
                        form.setFields([{ name: 'phone', errors: [] }])
                      }}
                    />
                  </Form.Item>
                  {isNewPhone && <p className="af-form-hint af-known-customer">Khách mới: nhập tên và địa chỉ bên dưới.</p>}
                  {contactCollapsed ? (
                    <div className="af-intake-contact">
                      <div className="af-cell-stack">
                        <strong>{recipient}</strong>
                        <small>{customerFacts}</small>
                        {delivery && (
                          <span>
                            {address}
                            {area ? ` · ${area}` : ''}
                          </span>
                        )}
                      </div>
                      <Button size="small" icon={<Pencil size={14} />} onClick={() => setEditingFor(customer?.id)}>
                        Sửa
                      </Button>
                    </div>
                  ) : (
                    customer && <p className="af-form-hint af-known-customer">{customerFacts}</p>
                  )}
                  <Form.Item
                    name="customer"
                    label="Tên người nhận"
                    hidden={contactCollapsed}
                    rules={[
                      { required: needsCustomer, whitespace: true, message: 'Nhập tên người nhận.' },
                      { max: 150, message: 'Tối đa 150 ký tự.' },
                    ]}
                  >
                    <Input placeholder={needsCustomer ? 'Tên khách đặt nước' : 'Để trống nếu là khách vãng lai'} />
                  </Form.Item>
                  {lastOrder && (
                    <div className="af-intake-last">
                      <div className="af-cell-stack">
                        <small>Đơn gần nhất · {orderedAtOf(lastOrder).label}</small>
                        <span>{lastOrder.items}</span>
                        <small>{currency(lastOrder.total)}</small>
                      </div>
                      <Button
                        color="primary"
                        variant="outlined"
                        icon={<RotateCcw size={15} />}
                        disabled={loadingProducts}
                        onClick={() => reorder(lastOrder)}
                      >
                        Đặt lại đơn này
                      </Button>
                    </div>
                  )}
                </FormSection>

                <FormSection title="Giao nhận">
                  <Row gutter={12}>
                    <Col xs={24} sm={14}>
                      <Form.Item name="method" label="Hình thức nhận" rules={[{ required: true }]}>
                        <Segmented
                          disabled={!!editing}
                          block
                          options={[
                            { value: 'Giao tận nơi', label: 'Giao tận nơi' },
                            { value: 'Tại quầy', label: 'Tại quầy' },
                          ]}
                        />
                      </Form.Item>
                    </Col>
                    <Col xs={24} sm={10}>
                      <Form.Item name="channel" label="Kênh tiếp nhận" rules={[{ required: true }]}>
                        <Select
                          disabled={!!editing}
                          options={['Điện thoại', 'Tại quầy', 'Tin nhắn'].map((value) => ({ value, label: value }))}
                        />
                      </Form.Item>
                    </Col>
                  </Row>
                  {delivery && (
                    <>
                      {addressesFailed && (
                        <Alert
                          type="warning"
                          style={{ marginBottom: 16 }}
                          title="Không tải được địa chỉ đã lưu."
                          action={<Button onClick={() => void refetchAddresses()}>Thử lại</Button>}
                        />
                      )}
                      <Form.Item
                        name="area"
                        label="Phường/Xã"
                        hidden={contactCollapsed}
                        rules={[{ max: 150, message: 'Tối đa 150 ký tự.' }]}
                      >
                        <WardSelect />
                      </Form.Item>
                      <Form.Item
                        name="address"
                        label="Địa chỉ giao hàng"
                        hidden={contactCollapsed}
                        rules={[
                          { required: true, whitespace: true, message: 'Nhập địa chỉ giao hàng.' },
                          { max: 255, message: 'Tối đa 255 ký tự.' },
                        ]}
                      >
                        <AutoComplete
                          options={addresses?.map((saved) => ({ value: saved.line }))}
                          placeholder="Số nhà, tên đường"
                          onSelect={(value: string) => {
                            const saved = addresses?.find((item) => item.line === value)
                            if (saved) applyAddress(saved)
                          }}
                        />
                      </Form.Item>
                      {!editing && (
                        <Form.Item
                          name="stairFloor"
                          label="Số tầng đi thang bộ"
                          rules={[
                            { required: true, message: 'Nhập số tầng, tầng trệt là 0.' },
                            { type: 'integer', min: 0, max: 30, message: 'Số tầng từ 0 đến 30.' },
                          ]}
                        >
                          <InputNumber min={0} max={30} precision={0} style={{ width: '100%' }} />
                        </Form.Item>
                      )}
                      <Form.Item
                        noStyle
                        shouldUpdate={(previous: IntakeValues, next: IntakeValues) =>
                          previous.deliveryDate !== next.deliveryDate || previous.slot !== next.slot
                        }
                      >
                        {({ getFieldValue }) => {
                          const date: Dayjs | undefined = getFieldValue('deliveryDate')
                          const legacy: Dayjs | undefined = getFieldValue('appointment')
                          const legacyUntil: Dayjs | undefined = getFieldValue('appointmentUntil')
                          // Đơn cũ hẹn giờ lẻ: giữ được giờ đó khi vẫn để đúng ngày cũ.
                          const keepLegacy = legacy && date?.isSame(legacy, 'day')
                          return (
                            <Row gutter={12}>
                              <Col span={10}>
                                <Form.Item name="deliveryDate" label="Ngày nhận">
                                  <DatePicker
                                    format="DD/MM/YYYY"
                                    disabledDate={(day) => day.isBefore(dayjs(), 'day')}
                                    onChange={() => form.setFieldValue('slot', undefined)}
                                    style={{ width: '100%' }}
                                  />
                                </Form.Item>
                              </Col>
                              <Col span={14}>
                                <Form.Item
                                  name="slot"
                                  label="Khung giờ"
                                  rules={[
                                    {
                                      validator: (_, value?: IntakeValues['slot']) => {
                                        if (date && !value) return Promise.reject(new Error('Chọn khung giờ.'))
                                        if (!date && value && value !== 'legacy') return Promise.reject(new Error('Chọn ngày nhận.'))
                                        if (date && value && value !== 'legacy' && slotStarted(date, value))
                                          return Promise.reject(new Error('Khung giờ này đã bắt đầu.'))
                                        return Promise.resolve()
                                      },
                                    },
                                  ]}
                                >
                                  <Select
                                    allowClear
                                    placeholder="Giao sớm nhất"
                                    options={[
                                      ...(keepLegacy
                                        ? [
                                            {
                                              value: 'legacy',
                                              label: `Giữ giờ cũ ${withWindowEnd(legacy.format('HH:mm'), legacyUntil?.toISOString())}`,
                                            },
                                          ]
                                        : []),
                                      ...DELIVERY_SLOTS.map((slot) => ({
                                        value: slot.key,
                                        label: slotText(slot),
                                        disabled: !date || slotStarted(date, slot.key),
                                      })),
                                    ]}
                                  />
                                </Form.Item>
                              </Col>
                            </Row>
                          )
                        }}
                      </Form.Item>
                    </>
                  )}
                </FormSection>
              </div>

              <div>
                <FormSection title="Sản phẩm">
                  {quickProducts.length > 0 && (
                    <div className="af-quick-products" role="group" aria-label="Chọn nhanh sản phẩm bán chạy">
                      <small>Bán chạy</small>
                      {quickProducts.map((product) => (
                        <Button
                          key={product!.id}
                          size="small"
                          icon={<Plus size={14} />}
                          title={product!.name}
                          aria-label={`Thêm ${product!.name}`}
                          onClick={() => form.setFieldValue('lines', addQuickLine(form.getFieldValue('lines') ?? [], product!.id))}
                        >
                          {shortProductName(product!.name)}
                        </Button>
                      ))}
                    </div>
                  )}
                  <Form.List name="lines">
                    {(fields, { add, remove }) => (
                      <>
                        {fields.map((field, index) => {
                          const chosen = productOf(lines[field.name]?.productId)
                          return (
                            <div className="af-order-line-form" key={field.key}>
                              <Form.Item
                                name={[field.name, 'productId']}
                                label={`Sản phẩm ${index + 1}`}
                                extra={chosen && priceAndStock(chosen)}
                                rules={[
                                  { required: true, message: 'Chọn sản phẩm.' },
                                  {
                                    validator: (_, value) =>
                                      value === undefined ||
                                      lines.filter((line, other) => other !== field.name && line?.productId === value).length === 0
                                        ? Promise.resolve()
                                        : Promise.reject(new Error('Sản phẩm đã có ở dòng khác; tăng số lượng thay vì thêm dòng.')),
                                  },
                                ]}
                              >
                                <Select
                                  loading={loadingProducts}
                                  showSearch={{ optionFilterProp: 'label' }}
                                  placeholder="Chọn sản phẩm"
                                  // Ô hẹp nên chỉ hiện tên; mã, giá, tồn nằm ở danh sách chọn và dòng dưới ô.
                                  labelRender={({ value, label }) => productOf(String(value))?.name ?? label}
                                  optionRender={({ value }) => {
                                    const product = productOf(String(value))
                                    return (
                                      product && (
                                        <div className="af-intake-option">
                                          <span>{product.name}</span>
                                          <small>
                                            {product.sku} · {priceAndStock(product)}
                                          </small>
                                        </div>
                                      )
                                    )
                                  }}
                                  options={products.map((product) => ({
                                    value: product.id,
                                    label: `${product.sku} ${product.name}`,
                                    disabled: !product.sellable,
                                  }))}
                                />
                              </Form.Item>
                              <Form.Item
                                name={[field.name, 'quantity']}
                                label="Số lượng"
                                rules={[
                                  { required: true, message: 'Nhập số lượng.' },
                                  { type: 'integer', min: 1, message: 'Nhập số nguyên dương.' },
                                ]}
                              >
                                <InputNumber min={1} precision={0} style={{ width: '100%' }} />
                              </Form.Item>
                              <Button
                                type="text"
                                danger
                                aria-label={`Xóa sản phẩm ${index + 1}`}
                                icon={<Trash2 size={17} />}
                                onClick={() => remove(field.name)}
                                disabled={fields.length === 1}
                              />
                            </div>
                          )
                        })}
                        <Button type="dashed" block icon={<Plus size={16} />} onClick={() => add({ quantity: 1 })}>
                          Thêm sản phẩm
                        </Button>
                      </>
                    )}
                  </Form.List>
                </FormSection>

                <FormSection title="Ghi chú">
                  <Form.Item name="note" rules={[{ max: 500, message: 'Tối đa 500 ký tự.' }]}>
                    <TextArea aria-label="Ghi chú" rows={3} maxLength={500} placeholder="Hướng dẫn tìm địa chỉ, lưu ý giao nhận..." />
                  </Form.Item>
                  <p className="af-form-hint">
                    Đơn mới ở trạng thái chờ xác nhận. Tồn kho được kiểm tra và giữ hàng khi xác nhận đơn.
                    {' Khách chưa có vỏ để đổi đặt cọc riêng khi nhận hàng, không gộp vào tiền hàng.'}
                  </p>
                </FormSection>
              </div>
            </div>
          </KeepHeight>
        </Form>
      )}
    </Modal>
  )
}
