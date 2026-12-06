import { useState } from 'react'
import { Button, Card, Space, Tag, Typography } from 'antd'
import { Droplets, Minus, Plus, ShoppingCart } from 'lucide-react'
import { Link } from 'react-router'
import { currency } from '@/shared/utils/format'
import type { ShopProduct } from '../shopService'

function ShopImage({ product }: { product: ShopProduct }) {
  const [failed, setFailed] = useState(false)
  return product.image && !failed ? (
    <img src={product.image} alt={product.name} className="af-product-image" loading="lazy" onError={() => setFailed(true)} />
  ) : (
    <div className="af-product-placeholder">
      <Droplets size={32} strokeWidth={1.5} aria-hidden />
    </div>
  )
}

type Props = {
  product: ShopProduct
  /** Số lượng đang có trong giỏ; lớn hơn 0 thì nút hiện "Thêm (n)". */
  inCart: number
  /** Thêm số lượng khách chọn trên thẻ (mặc định 1). */
  onAdd: (quantity: number) => void
}

const MAX_QUANTITY = 99

/** Thẻ sản phẩm của cửa hàng: ảnh, thương hiệu, tên, giá, ô số lượng và nút thêm vào giỏ. */
export function ShopProductCard({ product, inCart, onAdd }: Props) {
  const href = `/shop/products/${encodeURIComponent(product.id)}`
  const [quantity, setQuantity] = useState(1)
  const soldOut = product.available === false
  return (
    <Card
      className="af-product-card af-shop-card"
      cover={
        // Bấm ảnh cũng mở chi tiết; bàn phím và trình đọc màn hình dùng link ở tên nên bỏ khỏi thứ tự Tab.
        <Link to={href} className="af-shop-card-cover-link" tabIndex={-1} aria-hidden>
          <ShopImage product={product} />
        </Link>
      }
    >
      <div className="af-product-brand-line">
        <span>{product.brand}</span>
        {product.available === false && <Tag>Tạm hết hàng</Tag>}
      </div>
      <Typography.Title level={5} className="af-product-name" ellipsis={{ rows: 2, tooltip: product.name }}>
        <Link to={href}>{product.name}</Link>
      </Typography.Title>
      <div className="af-shop-card-price">
        <strong className="af-money af-shop-price">{currency(product.price)}</strong>
        <small> / {product.unit.toLowerCase()}</small>
      </div>
      <div className="af-shop-card-footer">
        <Space.Compact className="af-shop-card-qty">
          <Button
            icon={<Minus size={14} />}
            aria-label="Giảm số lượng"
            disabled={soldOut || quantity <= 1}
            onClick={() => setQuantity(quantity - 1)}
          />
          <span className="af-shop-card-qty-value" aria-live="polite" aria-label={`Số lượng ${quantity}`}>
            {quantity}
          </span>
          <Button
            icon={<Plus size={14} />}
            aria-label="Tăng số lượng"
            disabled={soldOut || quantity >= MAX_QUANTITY}
            onClick={() => setQuantity(quantity + 1)}
          />
        </Space.Compact>
        <Button
          className="af-shop-add-button"
          type="primary"
          icon={<ShoppingCart size={15} />}
          disabled={soldOut}
          onClick={() => {
            onAdd(quantity)
            setQuantity(1)
          }}
        >
          {inCart ? `Thêm (${inCart})` : 'Thêm'}
        </Button>
      </div>
    </Card>
  )
}
