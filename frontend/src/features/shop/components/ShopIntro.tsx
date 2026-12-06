import { Button, Carousel, Skeleton } from 'antd'
import {
  ArrowRight,
  BadgeCheck,
  ClipboardList,
  Droplets,
  MapPin,
  PackageSearch,
  Phone,
  Recycle,
  ShoppingCart,
  Truck,
  UserRoundCheck,
} from 'lucide-react'
import { Link } from 'react-router'
import { articleDate } from '@/features/articles/articleApi'
import { usePublishedArticles } from '@/features/articles/useArticles'
import { DELIVERY_AREA } from '@/shared/address/hcmWards'
import { productCutoutImage } from '@/features/inventory/productImages'
import type { ShopProduct } from '../shopService'
import { formatPhone } from '@/shared/utils/format'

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
  const promos = [
    { icon: <Truck size={20} />, title: 'Giao tận nơi', text: 'Bình 19L, thùng chai giao tới nhà, văn phòng.' },
    { icon: <UserRoundCheck size={20} />, title: 'Không cần tài khoản', text: 'Chỉ cần tên, số điện thoại và địa chỉ.' },
    { icon: <Phone size={20} />, title: 'Cửa hàng gọi xác nhận', text: 'Nhân viên liên hệ để chốt giờ giao.' },
  ]
  const reasons = [
    { icon: <BadgeCheck size={24} />, title: 'Rõ lô, rõ hạn', text: 'Hàng nhập theo lô, lô hạn gần được xuất trước.' },
    { icon: <Droplets size={24} />, title: 'Chính hãng', text: 'Nhập trực tiếp từ nhà cung cấp, có phiếu nhập.' },
    { icon: <MapPin size={24} />, title: 'Giao theo khu vực', text: 'Đơn được xếp chuyến theo tuyến để giao nhanh.' },
    { icon: <Recycle size={24} />, title: 'Đổi vỏ tiện lợi', text: 'Giao bình mới, thu vỏ cũ trong cùng lần giao.' },
  ]
  const steps = [
    { icon: <ShoppingCart size={22} />, title: 'Chọn sản phẩm', text: 'Thêm bình, thùng vào giỏ.' },
    { icon: <ClipboardList size={22} />, title: 'Nhập địa chỉ', text: 'Tên, số điện thoại, nơi giao.' },
    { icon: <Truck size={22} />, title: 'Nhận hàng', text: 'Cửa hàng xác nhận và giao tới.' },
  ]

  return (
    <div className="af-shop-intro">
      <div className="af-shop-top">
        <div className="af-shop-banner-slider" role="region" aria-label="Banner giới thiệu cửa hàng">
          <section className="af-shop-banner" aria-label="Giới thiệu cửa hàng">
            <div className="af-shop-banner-copy">
              <span className="af-shop-banner-badge">
                <span aria-hidden /> Giao tận nơi tại {DELIVERY_AREA}
              </span>
              <h1>
                Nước uống sạch
                <br />
                <span className="af-shop-banner-accent">giao tận nhà</span>
              </h1>
              <p>
                Bình 19L, nước suối đóng chai, nước khoáng từ các thương hiệu quen thuộc. Đặt vài bước, cửa hàng{' '}
                <strong>giao tới tận cửa</strong>.
              </p>
              <div className="af-shop-banner-actions">
                <Button type="primary" size="large" icon={<ShoppingCart size={18} />} onClick={onShop}>
                  Đặt nước ngay
                </Button>
                {tel ? (
                  <Button size="large" icon={<Phone size={18} />} href={`tel:${tel}`}>
                    {formatPhone(phone)}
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
          {/* Mọi tin cùng một kiểu: ngày nhỏ ở trên, tiêu đề tối đa 2 dòng. */}
          <ul className="af-shop-news-list">
            {newsItems.map((article) => (
              <li key={article.slug}>
                <Link to={`/shop/news/${article.slug}`}>
                  {article.publishedOn && <small>{articleDate(article.publishedOn)}</small>}
                  <strong>{article.title}</strong>
                </Link>
              </li>
            ))}
          </ul>
        </aside>
      </div>

      <section className="af-shop-promos" aria-label="Ưu đãi">
        {promos.map((promo) => (
          <div key={promo.title} className="af-shop-promo">
            <span className="af-shop-promo-icon" aria-hidden>
              {promo.icon}
            </span>
            <div>
              <strong>{promo.title}</strong>
              <small>{promo.text}</small>
            </div>
          </div>
        ))}
      </section>

      <section className="af-shop-why" aria-labelledby="af-shop-why-title">
        <header className="af-shop-section-head">
          <span className="af-shop-kicker">Cam kết của cửa hàng</span>
          <h2 id="af-shop-why-title">Vì sao chọn chúng tôi</h2>
        </header>
        <div className="af-shop-why-grid">
          {reasons.map((reason, index) => (
            <div key={reason.title} className="af-shop-why-card">
              <span className="af-shop-why-index" aria-hidden>
                {String(index + 1).padStart(2, '0')}
              </span>
              <span className="af-shop-why-icon" aria-hidden>
                {reason.icon}
              </span>
              <strong>{reason.title}</strong>
              <span>{reason.text}</span>
            </div>
          ))}
        </div>
      </section>

      <section className="af-shop-steps" aria-labelledby="af-shop-steps-title">
        <header className="af-shop-section-head">
          <span className="af-shop-kicker">Nhanh và đơn giản</span>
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
        <Button type="primary" size="large" shape="round" className="af-shop-steps-cta" onClick={onShop}>
          Xem sản phẩm <ArrowRight size={16} aria-hidden />
        </Button>
      </section>
    </div>
  )
}
