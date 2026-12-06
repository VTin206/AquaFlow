import { Button, Carousel, Skeleton } from 'antd'
import { ClipboardList, Droplets, PackageSearch, Phone, ShoppingCart, Truck } from 'lucide-react'
import { Link } from 'react-router'
import { articleDate } from '@/features/articles/articleApi'
import { usePublishedArticles } from '@/features/articles/useArticles'
import { useInView } from '@/shared/hooks/useInView'
import { productCutoutImage } from '@/features/inventory/productImages'
import type { ShopProduct } from '../shopService'
import { ShopBestSellers } from './ShopBestSellers'
import { ShopFaq } from './ShopFaq'
import { ShopWaterEstimator } from './ShopWaterEstimator'

type Props = {
  phone?: string
  products: ShopProduct[]
  onShop: () => void
}

/**
 * Phần giới thiệu trước danh mục: banner kèm tin mới, ưu đãi, lý do chọn và cách đặt hàng.
 */
export function ShopIntro({ phone, products, onShop }: Props) {
  const withImage = products.filter((product) => product.image && product.available !== false)
  // Banner ưu tiên bình đã tách nền để ảnh nằm thẳng trên nền xanh; chưa có bản tách nền thì giữ ảnh gốc trong khung trắng.
  const cutouts = withImage.flatMap((product) => {
    const src = productCutoutImage(product.image)
    return src ? [{ id: product.id, name: product.name, src }] : []
  })
  const showcase = (
    cutouts.length ? cutouts : withImage.map((product) => ({ id: product.id, name: product.name, src: product.image }))
  ).slice(0, 9)
  const productSlides = showcase
  const tel = phone?.replace(/\s/g, '')
  const news = usePublishedArticles('NEWS')
  // Khung tin cạnh banner chỉ đủ chỗ cho vài bài mới nhất.
  const newsItems = (news.data ?? []).slice(0, 5)

  // Số liệu dưới banner lấy từ danh mục thật (không dùng con số quảng cáo).
  const available = products.filter((product) => product.available !== false)
  const brandCount = new Set(available.map((product) => product.brand).filter(Boolean)).size
  const stats = [
    { value: available.length, label: 'sản phẩm đang bán' },
    { value: brandCount, label: 'thương hiệu' },
    { value: 'TP.HCM', label: 'giao tận nơi' },
  ].filter((stat) => stat.value)
  const [stepsRef, stepsInView] = useInView<HTMLElement>()
  const steps = [
    { icon: <ShoppingCart size={22} />, title: 'Chọn sản phẩm', text: 'Thêm bình, thùng vào giỏ.' },
    { icon: <ClipboardList size={22} />, title: 'Nhập địa chỉ', text: 'Tên, số điện thoại, nơi giao.' },
    { icon: <Truck size={22} />, title: 'Nhận hàng', text: 'Cửa hàng giao tới tận nơi.' },
  ]

  return (
    <div className="af-shop-intro">
      <div className="af-shop-top">
        <div className="af-shop-banner-slider" role="region" aria-label="Banner giới thiệu cửa hàng">
          <section className="af-shop-banner" aria-label="Giới thiệu cửa hàng">
            <div className="af-shop-banner-copy">
              <h1>
                Nước uống sạch
                <br />
                giao tận nhà
              </h1>
              <p>Bình 19L, nước suối đóng chai, nước khoáng từ các thương hiệu quen thuộc. Đặt vài bước, cửa hàng giao tới tận cửa.</p>
              <div className="af-shop-banner-actions">
                <Button type="primary" size="large" icon={<ShoppingCart size={18} />} onClick={onShop}>
                  Đặt nước ngay
                </Button>
                {tel ? (
                  <Button size="large" icon={<Phone size={18} />} href={`tel:${tel}`}>
                    {phone}
                  </Button>
                ) : (
                  <Link to="/track">
                    <Button size="large" icon={<PackageSearch size={18} />}>
                      Tra cứu đơn
                    </Button>
                  </Link>
                )}
              </div>
              {available.length > 0 && (
                <dl className="af-shop-banner-stats">
                  {stats.map((stat) => (
                    <div key={stat.label}>
                      <dt>{stat.value}</dt>
                      <dd>{stat.label}</dd>
                    </div>
                  ))}
                </dl>
              )}
            </div>
            <div className={`af-shop-banner-art ${showcase.length ? '' : 'is-empty'}`}>
              <span className="af-shop-bubble is-a" aria-hidden />
              <span className="af-shop-bubble is-b" aria-hidden />
              <span className="af-shop-bubble is-c" aria-hidden />
              {showcase.length ? (
                <Carousel
                  className="af-shop-product-carousel"
                  autoplay={{ dotDuration: true }}
                  autoplaySpeed={3800}
                  speed={650}
                  effect="fade"
                  arrows
                  draggable
                  pauseOnHover={false}
                  pauseOnFocus={false}
                  pauseOnDotsHover={false}
                  infinite={productSlides.length > 1}
                >
                  {productSlides.map((product) => (
                    <div key={product.id} className="af-shop-product-slide">
                      {/* Bấm ảnh bình để mở trang chi tiết sản phẩm đó. */}
                      <Link to={`/shop/products/${encodeURIComponent(product.id)}`} title={`Xem ${product.name}`}>
                        <img
                          src={product.src}
                          alt={product.name}
                          className={`af-shop-product-item${cutouts.length ? ' is-cutout' : ''}`}
                          loading="lazy"
                        />
                      </Link>
                    </div>
                  ))}
                </Carousel>
              ) : (
                <Droplets size={120} strokeWidth={1.2} className="af-shop-banner-drop" aria-hidden />
              )}
            </div>
          </section>
        </div>
        <aside className="af-shop-news" aria-labelledby="af-shop-news-title">
          <h2 id="af-shop-news-title">Tin mới cập nhật</h2>
          {/* Khung tin luôn giữ chỗ để banner không nhảy bố cục khi tin tải xong hoặc chưa có tin. */}
          {news.isPending ? (
            <div className="af-shop-news-empty">
              <Skeleton active title={false} paragraph={{ rows: 4 }} />
            </div>
          ) : newsItems.length === 0 ? (
            <p className="af-shop-news-empty">Chưa có tin mới.</p>
          ) : null}
          {/* Tin mới nhất nổi bật kèm tóm tắt; các tin sau chỉ tiêu đề và ngày. */}
          <ul className="af-shop-news-list">
            {newsItems.map((article, index) => (
              <li key={article.slug} className={index === 0 ? 'is-featured' : undefined}>
                <Link to={`/shop/news/${article.slug}`}>
                  <strong>{article.title}</strong>
                  {index === 0 && article.summary && <span className="af-shop-news-summary">{article.summary}</span>}
                  {article.publishedOn && <small>{articleDate(article.publishedOn)}</small>}
                </Link>
              </li>
            ))}
          </ul>
        </aside>
      </div>
      <ShopBestSellers products={products} />

      <ShopWaterEstimator products={products} />

      <section ref={stepsRef} className={`af-shop-steps${stepsInView ? ' is-in-view' : ''}`} aria-labelledby="af-shop-steps-title">
        <header className="af-shop-section-head">
          <h2 id="af-shop-steps-title">Đặt hàng trong 3 bước</h2>
        </header>
        <ol>
          {steps.map((step, index) => (
            <li key={step.title}>
              <span className="af-shop-step-badge" aria-hidden>
                {step.icon}
                <em>{index + 1}</em>
              </span>
              <div>
                <strong>{step.title}</strong>
                <span>{step.text}</span>
              </div>
            </li>
          ))}
        </ol>
      </section>

      <ShopFaq />
    </div>
  )
}
