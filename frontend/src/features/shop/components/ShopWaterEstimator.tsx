import { useState } from 'react'
import { App, Button, Segmented } from 'antd'
import { ShoppingCart } from 'lucide-react'
import { Link, useOutletContext } from 'react-router'
import { currency } from '@/shared/utils/format'
import { useCartActions } from '../cart'
import { useBestSellerIds, type ShopProduct } from '../shopService'
import { jugsPerMonth } from '../waterEstimate'

const PEOPLE = [1, 2, 4, 6, 10, 20] as const

/** Bình lớn (từ 18 lít) còn hàng, ưu tiên bình bán chạy. */
function pickJug(products: ShopProduct[], ranked: string[]) {
  const jugs = products.filter((product) => product.available !== false && (product.catalog?.volumeMl ?? 0) >= 18000)
  return [...jugs].sort((a, b) => rank(ranked, a.id) - rank(ranked, b.id))[0]
}
const rank = (ranked: string[], id: string) => {
  const index = ranked.indexOf(id)
  return index < 0 ? Number.MAX_SAFE_INTEGER : index
}

/** Gợi ý số bình 19 lít cần mỗi tháng theo số người dùng, kèm nút thêm đúng số bình đó vào giỏ. */
export function ShopWaterEstimator({ products }: { products: ShopProduct[] }) {
  const [people, setPeople] = useState<number>(4)
  const ranked = useBestSellerIds()
  const cartActions = useCartActions()
  const openCart = useOutletContext<{ openCart?: () => void } | null>()?.openCart
  const { message } = App.useApp()
  const jug = pickJug(products, ranked)
  if (!jug) return null
  const liters = (jug.catalog?.volumeMl ?? 19000) / 1000
  const jugs = jugsPerMonth(people, liters)

  return (
    <section className="af-shop-estimate" aria-labelledby="af-shop-estimate-title">
      <div className="af-shop-estimate-copy">
        <h2 id="af-shop-estimate-title">Nhà bạn cần bao nhiêu bình mỗi tháng?</h2>
        <Segmented<number>
          className="af-shop-estimate-people"
          value={people}
          onChange={setPeople}
          options={PEOPLE.map((value) => ({ value, label: `${value} người` }))}
        />
      </div>
      <div className="af-shop-estimate-result" aria-live="polite">
        <span className="af-shop-estimate-count">
          <strong key={jugs}>{jugs}</strong> bình/tháng
        </span>
        <span className="af-shop-estimate-product">
          <Link to={`/shop/products/${encodeURIComponent(jug.id)}`}>{jug.name}</Link> · {currency(jug.price * jugs)}
        </span>
        <Button
          type="primary"
          size="large"
          icon={<ShoppingCart size={17} />}
          onClick={() => {
            cartActions.add(jug.id, jugs)
            message.success({
              key: 'shop-added',
              content: (
                <span className="af-shop-added-toast">
                  Đã thêm {jugs} bình {jug.name}
                  {openCart && (
                    <Button type="link" size="small" onClick={openCart}>
                      Xem giỏ
                    </Button>
                  )}
                </span>
              ),
            })
          }}
        >
          Thêm {jugs} bình vào giỏ
        </Button>
      </div>
    </section>
  )
}
