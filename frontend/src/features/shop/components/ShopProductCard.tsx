import { useState } from 'react'
import { Button, Card, Tag, Typography } from 'antd'
import { Droplets, ShoppingCart } from 'lucide-react'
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
  onAdd: () => void
}

/** Thẻ sản phẩm của cửa hàng: ảnh, thương hiệu, tên, giá và nút thêm vào giỏ. */
export function ShopProductCard({ product, inCart, onAdd }: Props) {
  const href = `/shop/products/${encodeURIComponent(product.id)}`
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
      <div className="af-shop-card-footer">
        <span>
          <strong className="af-money af-shop-price">{currency(product.price)}</strong>
          <small> / {product.unit.toLowerCase()}</small>
        </span>
        <Button
          className="af-shop-add-button"
          type="primary"
          icon={<ShoppingCart size={15} />}
          disabled={product.available === false}
          onClick={onAdd}
        >
          {inCart ? `Thêm (${inCart})` : 'Thêm'}
        </Button>
      </div>
    </Card>
  )
}
