import { App, Button } from 'antd'
import { ArrowRight } from 'lucide-react'
import { Link, useOutletContext } from 'react-router'
import { useInView } from '@/shared/hooks/useInView'
import { useCart, useCartActions } from '../cart'
import { useBestSellerIds, type ShopProduct } from '../shopService'
import { ShopProductCard } from './ShopProductCard'

const SHOWN = 4

/**
 * Hàng sản phẩm bán chạy ngay dưới banner trang chủ. Chưa có số liệu bán chạy thì lấy các sản phẩm còn hàng đầu danh mục.
 * Thêm vào giỏ chỉ báo một dòng ngắn (kèm nút Xem giỏ) để khách tiếp tục xem trang, không mở ngăn giỏ hàng.
 */
export function ShopBestSellers({ products }: { products: ShopProduct[] }) {
  const openCart = useOutletContext<{ openCart?: () => void } | null>()?.openCart
  const { message } = App.useApp()
  const cart = useCart()
  const cartActions = useCartActions()
  const ranked = useBestSellerIds()
  const [ref, inView] = useInView<HTMLElement>()
  const available = products.filter((product) => product.available !== false)
  const byId = new Map(available.map((product) => [product.id, product]))
  const best = ranked.flatMap((id) => byId.get(id) ?? [])
  const shown = [...best, ...available.filter((product) => !best.includes(product))].slice(0, SHOWN)
  if (!shown.length) return null

  return (
    <section ref={ref} className={`af-shop-best${inView ? ' is-in-view' : ''}`} aria-labelledby="af-shop-best-title">
      <div className="af-shop-best-head">
        <h2 id="af-shop-best-title">Bán chạy</h2>
        <Link to="/shop/drinks" className="af-shop-best-all">
          Xem tất cả sản phẩm <ArrowRight size={16} aria-hidden />
        </Link>
      </div>
      <div className="af-shop-best-grid">
        {shown.map((product, index) => (
          <div key={product.id} className="af-shop-best-item" style={{ animationDelay: `${index * 0.08}s` }}>
            <ShopProductCard
              product={product}
              inCart={cart.find((line) => line.productId === product.id)?.quantity ?? 0}
              onAdd={(quantity) => {
                cartActions.add(product.id, quantity)
                message.success({
                  key: 'shop-added',
                  content: (
                    <span className="af-shop-added-toast">
                      Đã thêm {quantity} {product.unit.toLowerCase()} {product.name}
                      {openCart && (
                        <Button type="link" size="small" onClick={openCart}>
                          Xem giỏ
                        </Button>
                      )}
                    </span>
                  ),
                })
              }}
            />
          </div>
        ))}
      </div>
    </section>
  )
}
