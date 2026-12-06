import { useEffect, useRef } from 'react'
import { Badge, Card, Col, Empty, Pagination, Row, Skeleton, type InputRef } from 'antd'
import { useLocation, useOutletContext, useSearchParams } from 'react-router'
import { QueryError } from '@/shared/components/QueryError'
import { useCart, useCartActions } from './cart'
import { ShopFilters } from './components/ShopFilters'
import { ShopProductCard } from './components/ShopProductCard'
import { ALL, filterProducts, type ShopFilterState } from './shopGroups'
import { SHOP_PAGE_SIZE, shopPage } from './shopPaging'
import { useBestSellerIds, useShopContact, useShopProducts } from './shopService'

function filtersFromParams(params: URLSearchParams): ShopFilterState {
  return {
    brand: params.get('brand') || ALL,
    group: params.get('group') || ALL,
    category: params.get('category') || ALL,
    query: params.get('q') || '',
  }
}

/** Catalog riêng cho mục Sản phẩm, tách khỏi trang chủ giới thiệu cửa hàng. */
export function DrinksPage() {
  const { openCart } = useOutletContext<{ openCart: () => void }>()
  const location = useLocation()
  const [searchParams, setSearchParams] = useSearchParams()
  const productsQuery = useShopProducts()
  const bestSellerIds = useBestSellerIds()
  const contact = useShopContact()
  const cartActions = useCartActions()
  const cart = useCart()
  const filters = filtersFromParams(searchParams)
  const catalogRef = useRef<HTMLElement>(null)
  const searchRef = useRef<InputRef>(null)
  const focusSearch = (location.state as { focusSearch?: number } | null)?.focusSearch

  const updateFilters = (next: Partial<ShopFilterState>) => {
    const merged = { ...filters, ...next }
    const params = new URLSearchParams()
    if (merged.brand !== ALL) params.set('brand', merged.brand)
    if (merged.group !== ALL) params.set('group', merged.group)
    if (merged.category !== ALL) params.set('category', merged.category)
    if (merged.query.trim()) params.set('q', merged.query.trim())
    setSearchParams(params, { replace: true })
  }

  const goTo = (page: number) => {
    const params = new URLSearchParams(searchParams)
    if (page > 1) params.set('page', String(page))
    else params.delete('page')
    setSearchParams(params)
  }

  useEffect(() => {
    requestAnimationFrame(() => catalogRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' }))
  }, [location.search])

  useEffect(() => {
    if (!focusSearch) return
    requestAnimationFrame(() => {
      catalogRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
      searchRef.current?.focus({ preventScroll: true })
    })
  }, [focusSearch])

  useEffect(() => {
    document.title = `Sản phẩm | ${contact?.storeName ?? 'AquaFlow'}`
  }, [contact?.storeName])

  const products = productsQuery.data ?? []
  const visible = filterProducts(products, filters, bestSellerIds)
  const paged = shopPage(visible, searchParams.get('page'))

  return (
    <div className="af-shop-page">
      <section id="products" ref={catalogRef} className="af-shop-catalog" aria-label="Danh sách sản phẩm">
        <ShopFilters products={products} filters={filters} visibleCount={visible.length} onChange={updateFilters} searchRef={searchRef} />

        {productsQuery.isError ? (
          <Card>
            <QueryError error={productsQuery.error} onRetry={productsQuery.refetch} />
          </Card>
        ) : productsQuery.isPending ? (
          <Skeleton active paragraph={{ rows: 8 }} />
        ) : visible.length === 0 ? (
          <Empty description="Không có sản phẩm phù hợp." />
        ) : (
          <>
            <Row gutter={[16, 16]}>
              {paged.items.map((product) => {
                const inCart = cart.find((line) => line.productId === product.id)?.quantity ?? 0
                const card = (
                  <ShopProductCard
                    product={product}
                    inCart={inCart}
                    onAdd={(quantity) => {
                      cartActions.add(product.id, quantity)
                      openCart()
                    }}
                  />
                )
                return (
                  <Col key={product.id} xs={12} md={8} xl={6}>
                    {bestSellerIds.includes(product.id) ? (
                      <Badge.Ribbon text="Bán chạy" color="red" className="af-shop-best-seller">
                        {card}
                      </Badge.Ribbon>
                    ) : (
                      card
                    )}
                  </Col>
                )
              })}
            </Row>
            <Pagination
              className="af-shop-pager"
              align="center"
              current={paged.page}
              pageSize={SHOP_PAGE_SIZE}
              total={visible.length}
              showSizeChanger={false}
              hideOnSinglePage
              onChange={goTo}
            />
          </>
        )}
      </section>
    </div>
  )
}
