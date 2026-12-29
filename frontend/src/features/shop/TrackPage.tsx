import { useEffect, useState } from 'react'
import { Alert, Button, Card, Form, Input, Result, Skeleton, Steps, Typography } from 'antd'
import { ChevronRight, LayoutDashboard, LogIn, Phone, ReceiptText, RefreshCw, Search, ShoppingBag } from 'lucide-react'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import { Money } from '@/shared/components/Money'
import { TransferQr } from '@/shared/payment/TransferQr'
import { dueTone } from '@/shared/utils/money'
import { currency } from '@/shared/utils/format'
import { accountDestination, isCustomer } from '@/features/auth/accountAccess'
import { useAuth } from '@/features/auth/useAuth'
import type { TrackedOrderSummary } from '@/features/live/orderTrackingApi'
import { OrderStatusTag } from '@/features/orders/components/OrderStatusTag'
import type { PublicOrder } from '@/features/orders/types'
import { useSettings } from '@/features/settings/settingsService'
import { CopyOrderCode } from './components/CopyOrderCode'
import { ShellDepositRow } from './components/ShellDepositRow'
import {
  useLookupOrderByCode,
  useLookupOrdersByPhone,
  useShopContact,
  useShopProducts,
  useTrackedOrder,
  useTrackedPaymentRequest,
  useTransferAccount,
} from './shopService'
import { formatDeliveryWindowShort } from '@/shared/utils/deliveryWindow'

const stepOf: Record<PublicOrder['status'], number> = {
  'Chờ xác nhận': 0,
  'Đã xác nhận': 1,
  'Đang chuẩn bị': 1,
  'Đang giao': 2,
  'Giao thất bại': 2,
  'Đã giao': 3,
  'Đã hoàn tất': 3,
  'Đã hủy': 0,
}

const placedAt = (value: string) =>
  new Date(value).toLocaleString('vi-VN', { hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit', year: 'numeric' })

/**
 * Tra cứu đơn không cần tài khoản (bố cục như trang tài khoản). Số điện thoại chỉ cho xem trạng thái các đơn gần nhất
 * (mã đơn đã che), vì người khác có thể biết số của khách; xem chi tiết (tên, địa chỉ, sản phẩm) phải nhập đúng mã đơn.
 */
function LookupForm() {
  const navigate = useNavigate()
  const lookupOrders = useLookupOrdersByPhone()
  const lookupByCode = useLookupOrderByCode()
  const { user } = useAuth()
  const [error, setError] = useState<string>()
  const [loading, setLoading] = useState(false)
  const [orders, setOrders] = useState<TrackedOrderSummary[]>()
  // Số điện thoại vừa tra, dùng kèm mã đơn khi khách mở chi tiết.
  const [phone, setPhone] = useState('')
  const [codeError, setCodeError] = useState<string>()
  const [opening, setOpening] = useState(false)
  const openByCode = async ({ orderCode }: { orderCode: string }) => {
    setOpening(true)
    setCodeError(undefined)
    try {
      const order = await lookupByCode(orderCode, phone)
      if (order.trackingToken) navigate(`/track/${order.trackingToken}`)
      else setCodeError('Không mở được đơn. Vui lòng thử lại.')
    } catch (caught) {
      setCodeError(caught instanceof Error ? caught.message : 'Không tìm thấy đơn.')
    } finally {
      setOpening(false)
    }
  }
  return (
    <div className="af-shop-page af-shop-account-page">
      <header>
        <h1>Tra cứu đơn không cần tài khoản</h1>
      </header>
      <div className="af-shop-account-grid">
        <section aria-label="Tra cứu đơn">
          <Form
            layout="vertical"
            requiredMark={false}
            onFinish={async ({ phone }: { phone: string }) => {
              setLoading(true)
              setError(undefined)
              setCodeError(undefined)
              setOrders(undefined)
              try {
                const found = await lookupOrders(phone)
                setPhone(phone)
                setOrders(found)
              } catch (caught) {
                setError(caught instanceof Error ? caught.message : 'Không tra cứu được đơn.')
              } finally {
                setLoading(false)
              }
            }}
          >
            <Form.Item
              name="phone"
              label="Số điện thoại đặt hàng"
              rules={[
                { required: true, whitespace: true, message: 'Nhập số điện thoại đã dùng khi đặt.' },
                {
                  validator: (_, value?: string) => {
                    const digits = (value ?? '').replace(/\D/g, '')
                    return !value?.trim() || (digits.length >= 9 && digits.length <= 12)
                      ? Promise.resolve()
                      : Promise.reject(new Error('Số điện thoại chưa đúng, ví dụ 0901 234 567.'))
                  },
                },
              ]}
            >
              <Input size="large" prefix={<Phone size={17} aria-hidden />} inputMode="tel" placeholder="0901 234 567" />
            </Form.Item>
            {error && <Alert type="error" showIcon title={error} style={{ marginBottom: 16 }} />}
            <Button
              type="primary"
              size="large"
              htmlType="submit"
              loading={loading}
              icon={<Search size={18} />}
              className="af-shop-account-submit"
            >
              Tra cứu
            </Button>
          </Form>
          {orders && (
            <div className="af-shop-track-results">
              <h2>{orders.length} đơn gần nhất</h2>
              <ul className="af-shop-orders af-shop-track-list" tabIndex={0} aria-label="Các đơn gần nhất">
                {orders.map((order) => (
                  <li key={`${order.maskedId}-${order.createdAt}`}>
                    <div className="af-shop-order-row af-shop-order-row-static">
                      <span className="af-shop-order-main">
                        <strong>{order.maskedId}</strong>
                        <small>
                          {placedAt(order.createdAt)}
                        </small>
                        {/* Chưa trả đồng nào thì số còn phải trả trùng tổng tiền bên cạnh, không ghi lại. */}
                        {order.status !== 'Đã hủy' && order.due > 0 && order.due < order.total && (
                          <small>Còn phải trả {currency(order.due)}</small>
                        )}
                      </span>
                      <Money value={order.total} />
                      <OrderStatusTag status={order.status} method={order.method} />
                    </div>
                  </li>
                ))}
              </ul>
              <Form layout="vertical" requiredMark={false} onFinish={openByCode} className="af-shop-track-open">
                <Form.Item
                  name="orderCode"
                  label="Xem chi tiết đơn"
                  extra="Để bảo vệ địa chỉ của bạn, nhập mã đơn đầy đủ (có trên trang xác nhận sau khi đặt hàng)."
                  rules={[{ required: true, whitespace: true, message: 'Nhập mã đơn, ví dụ AF-7K2MQX.' }]}
                >
                  <Input size="large" placeholder="AF-7K2MQX" autoCapitalize="characters" spellCheck={false} />
                </Form.Item>
                {codeError && <Alert type="error" showIcon title={codeError} style={{ marginBottom: 16 }} />}
                <Button block htmlType="submit" size="large" loading={opening} icon={<ChevronRight size={18} />}>
                  Xem đơn
                </Button>
              </Form>
            </div>
          )}
        </section>
        <section className="af-shop-account-side" aria-label="Lựa chọn khác">
          {user ? (
            <>
              <p>Bạn đang đăng nhập với tên {user.name}.</p>
              <Link to={accountDestination(user, '/shop/orders')}>
                <Button size="large" block icon={isCustomer(user) ? <ReceiptText size={18} /> : <LayoutDashboard size={18} />}>
                  {isCustomer(user) ? 'Đơn hàng của tôi' : 'Trang quản lý'}
                </Button>
              </Link>
            </>
          ) : (
            <>
              <p>Có tài khoản? Đăng nhập để xem mọi đơn đã đặt.</p>
              <Link to="/shop/account" state={{ from: '/shop/orders' }}>
                <Button size="large" block icon={<LogIn size={18} />}>
                  Đăng nhập
                </Button>
              </Link>
            </>
          )}
          <p>Chưa đặt đơn nào?</p>
          <Link to="/shop">
            <Button size="large" block icon={<ShoppingBag size={18} />}>
              Mua hàng không cần tài khoản
            </Button>
          </Link>
        </section>
      </div>
    </div>
  )
}

function TrackedOrder({ token }: { token: string }) {
  const location = useLocation()
  const navigate = useNavigate()
  // Khách chưa đăng nhập không đọc được cài đặt cửa hàng: số gọi và tài khoản nhận chuyển khoản lấy từ hồ sơ công khai.
  const { data: settings } = useSettings()
  const storePhone = useShopContact()?.phone ?? settings?.phone
  const account = useTransferAccount()
  const products = useShopProducts()
  const orderQuery = useTrackedOrder(token)
  const order = orderQuery.data
  const placed = (location.state as { placed?: boolean } | null)?.placed
  // Khách chọn trả khi nhận hàng thì không hiện QR; đơn chưa có trường này (cũ) vẫn hiện như trước.
  const canTransfer =
    !!order && order.paymentMethod !== 'COD' && order.status !== 'Đã hủy' && order.due > 0 && order.status !== 'Chờ xác nhận'
  // Mã thanh toán SePay để tiền vào tự khớp đơn; hỏi lại vài giây một lần để thấy đã thanh toán.
  const paymentRequest = useTrackedPaymentRequest(token, canTransfer).data
  useEffect(() => {
    if (paymentRequest?.status === 'PAID') void orderQuery.refetch()
  }, [paymentRequest?.status]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    document.title = order ? `Đơn ${order.id} | Theo dõi đơn` : 'Theo dõi đơn'
  }, [order])

  if (orderQuery.isPending) return <Skeleton active paragraph={{ rows: 8 }} />
  if (orderQuery.isError || !order)
    return (
      <Result
        status="404"
        title="Không tìm thấy đơn"
        subTitle="Liên kết không đúng hoặc đã hết hiệu lực. Tra cứu lại bằng số điện thoại đặt hàng."
        extra={
          <Button type="primary" onClick={() => navigate('/track')}>
            Tra cứu đơn
          </Button>
        }
      />
    )

  const cancelled = order.status === 'Đã hủy'
  const failed = order.status === 'Giao thất bại'
  // Giao xong thì cọc đã nằm trong sổ vỏ của khách, không còn là khoản sắp phải trả.
  const depositPending = order.depositRequested && !cancelled && stepOf[order.status] < 3

  return (
    <div className="af-shop-track">
      {placed && (
        <Alert
          type="success"
          showIcon
          title={`Đã gửi đơn ${order.id}`}
          description={
            order.status === 'Chờ xác nhận'
              ? 'Lưu lại trang này (hoặc chụp màn hình mã đơn) để theo dõi. Cửa hàng sẽ gọi xác nhận trong giờ làm việc.'
              : order.status === 'Đã xác nhận'
                ? 'Đơn hàng đã được xác nhận. Lưu lại trang này hoặc mã đơn để theo dõi tiến độ giao hàng.'
                : 'Lưu lại trang này hoặc mã đơn để theo dõi trạng thái đơn hàng.'
          }
        />
      )}
      <Card
        className="af-shop-track-card"
        title={
          <span className="af-shop-track-code">
            Đơn {order.id}
            <CopyOrderCode code={order.id} />
          </span>
        }
        extra={
          <Button
            type="text"
            icon={<RefreshCw size={16} />}
            aria-label="Cập nhật trạng thái"
            loading={orderQuery.isFetching}
            onClick={() => void orderQuery.refetch()}
          />
        }
      >
        {cancelled ? (
          <Alert
            type="warning"
            showIcon
            title="Đơn đã hủy"
            description="Liên hệ cửa hàng nếu cần đặt lại hoặc hỏi về khoản đã thanh toán."
          />
        ) : (
          <Steps
            size="small"
            current={stepOf[order.status]}
            status={failed ? 'error' : stepOf[order.status] === 3 ? 'finish' : 'process'}
            items={[
              {
                title: 'Đã đặt',
                content: order.createdAt
                  ? new Date(order.createdAt).toLocaleString('vi-VN', {
                      hour: '2-digit',
                      minute: '2-digit',
                      day: '2-digit',
                      month: '2-digit',
                    })
                  : undefined,
              },
              { title: 'Đã xác nhận' },
              { title: failed ? 'Giao chưa thành công' : 'Đang giao', content: failed ? 'Cửa hàng sẽ liên hệ hẹn lại' : undefined },
              {
                title: 'Đã nhận hàng',
                content: order.deliveredAt
                  ? new Date(order.deliveredAt).toLocaleString('vi-VN', {
                      hour: '2-digit',
                      minute: '2-digit',
                      day: '2-digit',
                      month: '2-digit',
                    })
                  : undefined,
              },
            ]}
          />
        )}
        <dl className="af-shop-track-info">
          <dt>Người nhận</dt>
          <dd>{order.customer}</dd>
          <dt>Địa chỉ</dt>
          <dd>{order.address}</dd>
          {order.appointment && (
            <>
              <dt>Giờ hẹn</dt>
              <dd>{formatDeliveryWindowShort(order.appointment, order.appointmentUntil)}</dd>
            </>
          )}
        </dl>
        <ul className="af-shop-cart af-shop-track-lines">
          {order.lines.map((line) => (
            <li key={line.productId}>
              <div>
                <strong>{line.name}</strong>
                <small>
                  {line.quantity} × {currency(line.unitPrice)}
                </small>
              </div>
              <span>{currency(line.quantity * line.unitPrice)}</span>
            </li>
          ))}
        </ul>
        <dl className="af-checkout-totals">
          <div>
            <dt>Tiền hàng</dt>
            <dd className="af-money">{currency(order.total - (order.deliveryFee ?? 0))}</dd>
          </div>
          <div>
            <dt>Phí giao</dt>
            <dd>{order.deliveryFee ? <span className="af-money">{currency(order.deliveryFee)}</span> : 'Miễn phí'}</dd>
          </div>
          <div className="is-total">
            <dt>{order.status === 'Chờ xác nhận' ? 'Tạm tính' : 'Tổng cộng'}</dt>
            <dd>
              <Money value={order.total} tone="due" />
            </dd>
          </div>
          {order.paid > 0 && (
            <div>
              <dt>Đã thanh toán</dt>
              <dd>
                <Money value={order.paid} tone="paid" />
              </dd>
            </div>
          )}
          {/* Đơn chờ giao lại: BE tạm tính số phải trả bằng 0, hiện ra sẽ tưởng khỏi trả tiền. */}
          {!cancelled && !(failed && order.due === 0 && order.paid < order.total) && (
            <div>
              <dt>Còn phải trả</dt>
              <dd>
                <Money value={order.due} tone={dueTone(order.due)} />
              </dd>
            </div>
          )}
          {depositPending && (
            <ShellDepositRow
              label="trả khi nhận hàng"
              lines={order.lines.map((line) => ({
                quantity: line.quantity,
                product: products.data?.find((item) => item.id === line.productId),
              }))}
            />
          )}
        </dl>
      </Card>

      {canTransfer && (
        <Card className="af-shop-track-card" title="Chuyển khoản">
          {account ? (
            <>
              <TransferQr
                settings={account}
                amount={order.due}
                note={paymentRequest?.status === 'PENDING' && paymentRequest.paymentCode ? paymentRequest.paymentCode : order.id}
              />
              <p className="af-form-hint">Giữ nguyên nội dung chuyển khoản để cửa hàng đối chiếu.</p>
            </>
          ) : (
            <p className="af-shop-transfer-off">Chưa hỗ trợ. Vui lòng thanh toán khi nhận hàng.</p>
          )}
        </Card>
      )}
      {order.status === 'Chờ xác nhận' && (
        <Alert
          type="info"
          showIcon
          title="Chờ cửa hàng xác nhận"
          description="Giá được chốt khi xác nhận. Sau đó trang này sẽ hiện mã QR nếu bạn muốn chuyển khoản trước."
        />
      )}

      <div className="af-shop-track-actions">
        {storePhone && (
          <Button icon={<Phone size={16} />} href={`tel:${storePhone.replace(/\s/g, '')}`}>
            Gọi cửa hàng
          </Button>
        )}
        <Link to="/shop" className="af-text-link">
          Tiếp tục mua
        </Link>
      </div>
      <Typography.Paragraph type="secondary" className="af-shop-track-privacy">
        Liên kết này chỉ dành cho bạn. Người có liên kết xem được tên, địa chỉ và sản phẩm của đơn.
      </Typography.Paragraph>
    </div>
  )
}

export function TrackPage() {
  const { token } = useParams()
  useEffect(() => {
    if (!token) document.title = 'Tra cứu đơn hàng'
  }, [token])
  if (!token) return <LookupForm />
  return (
    <div className="af-shop-page af-shop-narrow">
      <TrackedOrder token={token} />
    </div>
  )
}
