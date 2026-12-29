
package com.aquaflow.customer.order.application;

import com.aquaflow.customer.order.api.dto.OrderCreateRequest;
import com.aquaflow.customer.order.api.dto.GuestOrderCreateRequest;
import com.aquaflow.customer.order.api.dto.OrderItemRequest;
import com.aquaflow.customer.order.api.dto.OrderResponse;
import com.aquaflow.customer.order.domain.OrderStatus;
import com.aquaflow.customer.order.domain.Order;
import com.aquaflow.customer.order.domain.OrderChannel;
import com.aquaflow.customer.order.domain.FulfillmentType;
import com.aquaflow.customer.order.domain.OrderItem;
import com.aquaflow.customer.order.api.dto.OrderListItem;
import com.aquaflow.customer.order.api.dto.OrderPageResponse;
import com.aquaflow.customer.order.repository.OrderItemRepository;
import com.aquaflow.customer.order.repository.OrderQueryRepository;
import com.aquaflow.customer.order.repository.OrderRepository;
import com.aquaflow.shared.api.BadRequestException;
import com.aquaflow.shared.api.PageRequestParams;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.aquaflow.delivery.repository.DeliveryRepository;
import com.aquaflow.inventory.application.RedeliveryReservationService;
import com.aquaflow.inventory.application.ReservationLine;
import com.aquaflow.inventory.application.StockReservationService;
import com.aquaflow.inventory.domain.Product;
import com.aquaflow.inventory.repository.ProductRepository;
import com.aquaflow.shared.api.ConflictException;
import com.aquaflow.shared.api.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class OrderService {

    /** Giới hạn cửa sổ "tập đơn đang xử lý" để lượng dữ liệu luôn nhỏ. */
    public static final int MAX_WORKING_SET_DAYS = 90;

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final StockReservationService stockReservationService;
    private final ProductRepository productRepository;
    private final OrderQueryRepository orderQueryRepository;
    private final com.aquaflow.workspace.repository.StoreSettingsRepository storeSettings;
    private final DeliveryRepository deliveryRepository;
    private final RedeliveryReservationService redeliveryReservations;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public OrderService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            StockReservationService stockReservationService,
            ProductRepository productRepository,
            OrderQueryRepository orderQueryRepository,
            com.aquaflow.workspace.repository.StoreSettingsRepository storeSettings,
            DeliveryRepository deliveryRepository,
            RedeliveryReservationService redeliveryReservations,
            Clock clock,
            ApplicationEventPublisher events) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.stockReservationService = stockReservationService;
        this.productRepository = productRepository;
        this.orderQueryRepository = orderQueryRepository;
        this.storeSettings = storeSettings;
        this.deliveryRepository = deliveryRepository;
        this.redeliveryReservations = redeliveryReservations;
        this.clock = clock;
        this.events = events;
    }

    @Transactional
    public OrderResponse createForStaff(
            OrderCreateRequest request,
            Long createdBy) {

        if (request.channel() == OrderChannel.WEB) {
            throw new ConflictException(
                    "WEB orders must use the customer order flow");
        }

        return autoConfirm(createOrder(
                request,
                request.customerId(),
                createdBy,
                request.channel()));
    }

    @Transactional
    public OrderResponse createForCustomer(
            OrderCreateRequest request,
            Long customerId,
            Long userId) {

        if (customerId == null) {
            throw new NotFoundException(
                    "Customer profile not found for current account");
        }

        return placeCustomerOrder(request, customerId, userId, OrderChannel.WEB);
    }

    @Transactional
    public OrderResponse createForConfirmedMessageDraft(OrderCreateRequest request, Long customerId, Long userId) {
        if (request.channel() != OrderChannel.MESSAGE) {
            throw new BadRequestException("Expected a message order");
        }
        // Như đơn web: đủ hàng thì giữ hàng và xác nhận ngay, thiếu thì đơn chờ cửa hàng xử lý thay vì từ chối khách.
        return placeCustomerOrder(request, customerId, userId, OrderChannel.MESSAGE);
    }

    private OrderResponse placeCustomerOrder(OrderCreateRequest request, Long customerId, Long userId,
            OrderChannel channel) {
        var order = autoConfirm(createOrder(request, customerId, userId, channel));
        if (customerId != null && userId != null) {
            events.publishEvent(new OrderPlaced(order));
        }
        return order;
    }

    record OrderPlaced(OrderResponse order) {}

    /** Mọi đơn giao tận nơi, kể cả đơn nhân viên nhận qua điện thoại, tính phí giao theo số bình và số tầng. */
    static boolean quotesDeliveryFee(FulfillmentType fulfillmentType) {
        return fulfillmentType == FulfillmentType.DELIVERY;
    }

    /**
     * Phí giao cho các dòng hàng và số tầng, cùng cách tính lúc tạo đơn. Sản phẩm không còn bán bị bỏ qua
     * (lúc tạo đơn sẽ bị từ chối); không còn dòng hàng nào thì phí 0.
     */
    public BigDecimal deliveryFeeFor(List<OrderItemRequest> itemRequests, int stairFloor) {
        long units = 0, stairsUnits = 0;
        for (OrderItemRequest item : itemRequests) {
            var product = productRepository.findById(item.productId()).filter(Product::isActive);
            if (product.isEmpty()) continue;
            units += item.quantity();
            if (DeliveryPricing.carriesStairsFee(product.get().getUnit())) stairsUnits += item.quantity();
        }
        if (units == 0) return BigDecimal.ZERO;
        return DeliveryPricing.calculate(BigDecimal.ZERO, units, stairsUnits, stairFloor, storeSettings.deliveryFees())
                .deliveryFee();
    }

    /**
     * Đơn vãng lai (không đăng nhập) chỉ tự giữ hàng khi tổng số lượng nhỏ. Đơn lớn hơn ở lại "Chờ xác nhận" để
     * nhân viên gọi khách trước khi giữ hàng, tránh một đơn giả khóa cả kho.
     */
    public static final int GUEST_AUTO_CONFIRM_MAX_UNITS = 20;

    @Transactional
    public OrderResponse createForGuest(GuestOrderCreateRequest request) {
        long units = request.items().stream().mapToLong(OrderItemRequest::quantity).sum();
        OrderResponse created = createOrder(
                request.recipientName(),
                request.recipientPhone(),
                request.deliveryAddress(),
                request.deliveryArea(),
                request.requestedDeliveryAt(),
                request.items(),
                request.note(),
                null,
                null,
                OrderChannel.WEB,
                FulfillmentType.DELIVERY, request.stairFloor(), request.expectedTotal(),
                request.requestedDeliveryUntil(), request.paymentMethod());
        return units <= GUEST_AUTO_CONFIRM_MAX_UNITS ? autoConfirm(created) : created;
    }

    /**
     * Đơn khách đặt hoặc nhân viên nhập: đủ hàng thì tự giữ hàng và chuyển "Đã xác nhận" ngay, xếp chuyến hoặc bàn giao
     * tại quầy được luôn. Thiếu hàng thì đơn ở lại "Chờ xác nhận" để nhân viên gọi khách đổi món hoặc hủy.
     */
    private OrderResponse autoConfirm(OrderResponse created) {
        Order order = orderRepository.findForUpdateById(created.id())
                .orElseThrow(() -> new NotFoundException("Order not found: " + created.id()));
        var lines = orderItemRepository.findAllByOrder_Id(order.getId()).stream()
                .map(item -> new ReservationLine(item.getId(), item.getProductId(), item.getQuantity()))
                .toList();
        if (!stockReservationService.tryReserve(lines)) return created;
        order.transitionTo(OrderStatus.CONFIRMED);
        return toResponse(orderRepository.save(order));
    }

    private OrderResponse createOrder(
            OrderCreateRequest request,
            Long customerId,
            Long createdBy,
            OrderChannel channel) {

        return createOrder(
                request.recipientName(),
                request.recipientPhone(),
                request.deliveryAddress(),
                request.deliveryArea(),
                request.requestedDeliveryAt(),
                request.items(),
                request.note(),
                customerId,
                createdBy,
                channel,
                request.fulfillmentType(), request.stairFloor(), request.expectedTotal(),
                request.requestedDeliveryUntil(), request.paymentMethod());
    }

    private OrderResponse createOrder(
            String recipientName,
            String recipientPhone,
            String deliveryAddress,
            String deliveryArea,
            java.time.OffsetDateTime requestedDeliveryAt,
            List<OrderItemRequest> itemRequests,
            String note,
            Long customerId,
            Long createdBy,
            OrderChannel channel,
            FulfillmentType fulfillmentType, int stairFloor, BigDecimal expectedTotal,
            java.time.OffsetDateTime requestedDeliveryUntil,
            com.aquaflow.customer.order.domain.PaymentMethod paymentMethod) {

        com.aquaflow.customer.order.domain.PaymentMethod chosenPayment = webPaymentMethod(channel, paymentMethod);
        Order order = new Order(
                generateOrderCode(),
                customerId,
                createdBy,
                channel,
                fulfillmentType,
                recipientName,
                recipientPhone,
                deliveryAddress,
                deliveryArea,
                requestedDeliveryAt,
                BigDecimal.ZERO,
                quotesDeliveryFee(fulfillmentType)
                        ? (note == null ? "" : note + "\n") + "Số tầng đi thang bộ: " + stairFloor : note);
        order.scheduleDeliveryUntil(requestedDeliveryUntil);
        if (quotesDeliveryFee(fulfillmentType)) order.recordStairFloor(stairFloor);
        order.choosePaymentMethod(chosenPayment);

        BigDecimal subtotal = BigDecimal.ZERO;
        long units = 0, stairsUnits = 0;
        List<OrderItem> items = new java.util.ArrayList<>();

        for (OrderItemRequest itemRequest : itemRequests) {
            Product product = productRepository
                    .findById(itemRequest.productId())
                    .filter(Product::isActive)
                    .orElseThrow(() -> new NotFoundException(
                            "Active product not found: "
                                    + itemRequest.productId()));

            OrderItem item = new OrderItem(
                    order,
                    product.getId(),
                    itemRequest.quantity(),
                    product.getSalePrice());

            units += itemRequest.quantity();
            if (DeliveryPricing.carriesStairsFee(product.getUnit())) stairsUnits += itemRequest.quantity();
            items.add(item);
            subtotal = subtotal.add(item.getLineTotal());
        }

        BigDecimal fee = quotesDeliveryFee(fulfillmentType)
                ? DeliveryPricing.calculate(subtotal, units, stairsUnits, stairFloor, storeSettings.deliveryFees()).deliveryFee() : BigDecimal.ZERO;
        if (expectedTotal != null && expectedTotal.compareTo(subtotal.add(fee)) != 0)
            throw new ConflictException("Giá hoặc phí giao đã thay đổi. Vui lòng tải lại phí giao và kiểm tra tổng tiền.");
        order.updateAmounts(
                subtotal,
                BigDecimal.ZERO,
                fee);

        order.assignTrackingToken(TrackingTokens.generate());
        Order savedOrder = orderRepository.save(order);
        orderItemRepository.saveAll(items);

        return toResponse(savedOrder);
    }

    /**
     * Đơn web: lưu cách khách chọn trả tiền, thiếu thì coi là trả khi nhận hàng. Chuyển khoản trước chỉ nhận khi cửa
     * hàng đã công bố tài khoản nhận tiền (trang đặt hàng cũng khóa lựa chọn này khi chưa có). Đơn tại quầy: null.
     */
    private com.aquaflow.customer.order.domain.PaymentMethod webPaymentMethod(
            OrderChannel channel, com.aquaflow.customer.order.domain.PaymentMethod requested) {
        if (channel != OrderChannel.WEB) return null;
        if (requested != com.aquaflow.customer.order.domain.PaymentMethod.TRANSFER)
            return com.aquaflow.customer.order.domain.PaymentMethod.COD;
        if (storeSettings.get().settings().bankAccount() == null)
            throw new com.aquaflow.shared.api.BadRequestException("Cửa hàng chưa nhận chuyển khoản. Vui lòng chọn trả khi nhận hàng.");
        return requested;
    }

    /** Mã ngẫu nhiên; trùng mã đã có (rất hiếm) thì sinh lại. Cột order_code UNIQUE chặn nốt trường hợp tranh chấp. */
    private String generateOrderCode() {
        for (int attempt = 0; attempt < MAX_ORDER_CODE_ATTEMPTS; attempt++) {
            String code = OrderCodes.generate();
            if (!orderRepository.existsByOrderCode(code)) return code;
        }
        throw new IllegalStateException("Could not allocate a unique order code");
    }

    private static final int MAX_ORDER_CODE_ATTEMPTS = 5;

    /** Trang Đơn hàng: lọc/tìm/phân trang ở SQL, mới nhất trước. */
    public OrderPageResponse search(OrderSearch search, PageRequestParams page) {
        OrderQueryRepository.IdPage ids = orderQueryRepository.search(search, page);
        return new OrderPageResponse(
                listItems(ids.ids()), page.page(), page.size(), ids.total(), page.totalPages(ids.total()),
                orderQueryRepository.statusCounts());
    }

    /** Đơn còn việc phải làm cộng đơn tạo trong {@code days} ngày gần nhất, cho các màn hình vận hành. */
    public List<OrderListItem> workingSet(int days) {
        if (days < 1 || days > MAX_WORKING_SET_DAYS) {
            throw new BadRequestException("days must be between 1 and " + MAX_WORKING_SET_DAYS);
        }
        OffsetDateTime since = OffsetDateTime.now(clock).minusDays(days);
        return listItems(orderQueryRepository.workingSetIds(since));
    }

    /** Lịch sử đơn của một khách cho nhân viên (hồ sơ khách), mới nhất trước. */
    public List<OrderListItem> customerOrders(long customerId) {
        return listItems(orderQueryRepository.customerOrderIds(customerId));
    }

    /** Nạp đơn, dòng hàng và số dư thanh toán theo lô, giữ đúng thứ tự {@code ids}. */
    private List<OrderListItem> listItems(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        Map<Long, Order> orders = orderRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Order::getId, Function.identity()));
        Map<Long, List<OrderItem>> items = itemsByOrder(ids);
        Map<Long, OrderQueryRepository.Balance> balances = orderQueryRepository.balances(ids);
        Set<Long> failed = orderQueryRepository.lastAttemptFailed(ids);
        return ids.stream()
                .filter(orders::containsKey)
                .map(id -> {
                    OrderQueryRepository.Balance balance = balances.getOrDefault(id, OrderQueryRepository.Balance.ZERO);
                    return new OrderListItem(toResponse(orders.get(id), items.getOrDefault(id, List.of())),
                            balance.paid(), balance.due(), balance.refundDue(), balance.returned(), failed.contains(id));
                })
                .toList();
    }

    private Map<Long, List<OrderItem>> itemsByOrder(Collection<Long> orderIds) {
        return orderItemRepository.findAllByOrder_IdIn(orderIds).stream()
                .sorted(Comparator.comparing(OrderItem::getId))
                .collect(Collectors.groupingBy(item -> item.getOrder().getId()));
    }

    @Transactional
    public Optional<OrderResponse> transitionStatus(
            Long id,
            OrderStatus nextStatus) {

        // Hủy đơn đang nằm trong chuyến: khóa chuyến trước đơn, đúng thứ tự khóa của luồng chuyến giao.
        if (nextStatus == OrderStatus.CANCELLED) {
            deliveryRepository.activeTripOf(id).ifPresent(deliveryRepository::lockTrip);
        }

        return orderRepository.findForUpdateById(id)
                .map(order -> {
                    OrderStatus previousStatus = order.getStatus();
                    if (nextStatus == OrderStatus.CANCELLED && isPreparedRedelivery(order)) {
                        return toResponse(cancelPreparedRedelivery(order));
                    }
                    order.transitionTo(nextStatus);
                    if (nextStatus == OrderStatus.CANCELLED) {
                        // Đơn hủy không còn đi chuyến nào; để lại sẽ chặn xuất kho và khởi hành cả chuyến.
                        deliveryRepository.removeFromPendingTrip(id);
                    }

                    if (nextStatus == OrderStatus.CONFIRMED) {
                        stockReservationService.reserve(
                                orderItemRepository.findAllByOrder_Id(id)
                                        .stream()
                                        .map(item -> new ReservationLine(
                                                item.getId(),
                                                item.getProductId(),
                                                item.getQuantity()))
                                        .toList());
                    }

                    if (nextStatus == OrderStatus.CANCELLED
                            && previousStatus != OrderStatus.PENDING) {
                        stockReservationService.release(
                                orderItemRepository.findAllByOrder_Id(id)
                                        .stream()
                                        .map(OrderItem::getId)
                                        .toList());
                    }

                    Order savedOrder = orderRepository.save(order);
                    return toResponse(savedOrder);
                });
    }

    /** Khách không lấy đơn giao thất bại nữa: hàng hoàn đã kiểm nhận về kho nên chỉ cần thôi chờ giao lại. */
    @Transactional
    public Optional<OrderResponse> declineRedelivery(Long id) {
        return orderRepository.findForUpdateById(id).map(order -> {
            order.declineRedelivery();
            return toResponse(orderRepository.save(order));
        });
    }

    /** Đơn giao thất bại đã được đưa vào chuyến giao lại nhưng chưa xuất kho lần mới. */
    private boolean isPreparedRedelivery(Order order) {
        return order.getStatus() == OrderStatus.PREPARING
                && order.getFulfillmentType() == FulfillmentType.DELIVERY
                && order.isDeliveryFailed()
                && deliveryRepository.hasDispatch(order.getId());
    }

    /**
     * Hủy lần giao lại đã chuẩn bị: chỉ nhả phần hàng giữ cho lần giao lại (giữ nguyên lịch sử xuất kho lần trước),
     * gỡ đơn khỏi chuyến và đưa đơn về trạng thái đã hủy do giao thất bại, như khi bỏ đơn khỏi chuyến.
     */
    private Order cancelPreparedRedelivery(Order order) {
        var lines = orderItemRepository.findAllByOrder_Id(order.getId()).stream()
                .map(item -> new ReservationLine(item.getId(), item.getProductId(), item.getQuantity()))
                .toList();
        redeliveryReservations.releaseBeforeDispatch(lines);
        deliveryRepository.removeFromPendingTrip(order.getId());
        order.cancelPreparedRedelivery();
        return orderRepository.save(order);
    }

    /**
     * Sửa đơn còn chờ xác nhận (chưa giữ hàng nên không đụng tồn kho): thay người nhận, địa chỉ, giờ hẹn, ghi chú và
     * toàn bộ dòng hàng theo giá hiện tại, phí giao tính lại theo {@link #editedDeliveryFee}. Tổng mới nhỏ hơn số khách đã
     * trả thì phần dư thành số phải hoàn ({@code order_payment_balances.refund_due}), hoàn bằng phiếu chi như đơn trả hàng.
     */
    @Transactional
    public OrderResponse updatePending(Long id, com.aquaflow.customer.order.api.dto.OrderUpdateRequest request) {
        Order order = orderRepository.findForUpdateById(id)
                .orElseThrow(() -> new NotFoundException("Order not found: " + id));
        // Đơn web tự xác nhận ngay khi đủ hàng, nên đơn đã xác nhận (chưa lên chuyến) vẫn phải sửa được.
        boolean reserved = order.getStatus() == OrderStatus.CONFIRMED;
        if (order.getStatus() != OrderStatus.PENDING && !reserved) {
            throw new ConflictException("Chỉ sửa được đơn chờ xác nhận hoặc đã xác nhận, chưa lên chuyến");
        }
        if (order.getFulfillmentType() == FulfillmentType.DELIVERY
                && (isBlank(request.recipientName()) || isBlank(request.recipientPhone()) || isBlank(request.deliveryAddress()))) {
            throw new BadRequestException("Recipient name, recipient phone, and delivery address are required for delivery orders");
        }

        BigDecimal subtotal = BigDecimal.ZERO;
        long units = 0, stairsUnits = 0;
        List<OrderItem> items = new java.util.ArrayList<>();
        for (OrderItemRequest itemRequest : request.items()) {
            Product product = productRepository.findById(itemRequest.productId())
                    .filter(Product::isActive)
                    .orElseThrow(() -> new NotFoundException("Active product not found: " + itemRequest.productId()));
            OrderItem item = new OrderItem(order, product.getId(), itemRequest.quantity(), product.getSalePrice());
            units += itemRequest.quantity();
            if (DeliveryPricing.carriesStairsFee(product.getUnit())) stairsUnits += itemRequest.quantity();
            items.add(item);
            subtotal = subtotal.add(item.getLineTotal());
        }
        BigDecimal fee = editedDeliveryFee(order, units, stairsUnits);

        order.updateDetails(request.recipientName(), request.recipientPhone(), request.deliveryAddress(),
                request.deliveryArea(), request.requestedDeliveryAt(), request.requestedDeliveryUntil(), request.note());
        order.updateAmounts(subtotal, BigDecimal.ZERO, fee);
        List<OrderItem> oldItems = orderItemRepository.findAllByOrder_Id(id);
        if (reserved) stockReservationService.discardForEdit(oldItems.stream().map(OrderItem::getId).toList());
        orderItemRepository.deleteAll(oldItems);
        orderItemRepository.flush();
        List<OrderItem> saved = orderItemRepository.saveAll(items);
        // Giữ lại hàng theo dòng mới; thiếu hàng thì ném lỗi và cả lần sửa được hoàn tác.
        if (reserved) stockReservationService.reserve(saved.stream()
                .map(item -> new ReservationLine(item.getId(), item.getProductId(), item.getQuantity())).toList());
        return toResponse(orderRepository.save(order));
    }

    /**
     * Phí giao sau khi sửa dòng hàng. Đơn giao tận nơi tính lại như lúc đặt (số bình, số bình phải vác và số tầng đã
     * lưu, theo mức phí hiện hành). Đơn tại quầy và đơn cũ không rõ số tầng thì giữ nguyên phí đang có.
     */
    private BigDecimal editedDeliveryFee(Order order, long units, long stairsUnits) {
        if (!quotesDeliveryFee(order.getFulfillmentType())
                || order.getStairFloor() == null) {
            return order.getDeliveryFee();
        }
        return DeliveryPricing.calculate(BigDecimal.ZERO, units, stairsUnits, order.getStairFloor(),
                storeSettings.deliveryFees()).deliveryFee();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** Khách tự hủy đơn của mình khi cửa hàng chưa chuẩn bị hàng; đơn đã giữ hàng thì nhả hàng. */
    @Transactional
    public OrderResponse cancelForCustomer(Long id, Long customerId) {
        Order order = orderRepository.findForUpdateById(id)
                .filter(found -> customerId.equals(found.getCustomerId()))
                .orElseThrow(() -> new NotFoundException("Order not found: " + id));
        boolean reserved = order.getStatus() == OrderStatus.CONFIRMED;
        if (order.getStatus() != OrderStatus.PENDING && !reserved) {
            throw new ConflictException("Cửa hàng đã chuẩn bị đơn, vui lòng gọi cửa hàng để hủy.");
        }
        // Đơn đã có tiền thì hủy xong cửa hàng phải hoàn tiền, nên khách gọi cửa hàng thay vì tự hủy. Đọc số đã trả
        // sau khi khóa đơn: phiếu thu (kể cả SePay) cũng khóa đơn, nên tiền vào đúng lúc bấm hủy vẫn bị thấy.
        BigDecimal paid = orderQueryRepository.balances(List.of(id))
                .getOrDefault(id, OrderQueryRepository.Balance.ZERO).paid();
        if (paid.signum() > 0) {
            throw new ConflictException("Đơn đã thanh toán, vui lòng gọi cửa hàng để hủy và nhận lại tiền.");
        }
        order.transitionTo(OrderStatus.CANCELLED);
        if (reserved) stockReservationService.release(orderItemRepository.findAllByOrder_Id(id).stream()
                .map(OrderItem::getId).toList());
        return toResponse(orderRepository.save(order));
    }

    public List<OrderResponse> findAllByCustomerId(Long customerId) {
        List<Order> orders = orderRepository.findAllByCustomerId(customerId);
        if (orders.isEmpty()) return List.of();
        Map<Long, List<OrderItem>> items = itemsByOrder(orders.stream().map(Order::getId).toList());
        return orders.stream()
                .map(order -> toResponse(order, items.getOrDefault(order.getId(), List.of())))
                .toList();
    }

    public Optional<OrderResponse> findByIdAndCustomerId(
            Long id,
            Long customerId) {

        return orderRepository.findByIdAndCustomerId(id, customerId)
                .map(this::toResponse);
    }

    public Optional<OrderResponse> findById(Long id) {
        return orderRepository.findById(id)
                .map(this::toResponse);
    }

    private OrderResponse toResponse(Order order) {
        return toResponse(order, orderItemRepository.findAllByOrder_Id(order.getId()));
    }

    private OrderResponse toResponse(Order order, List<OrderItem> orderItems) {
        List<OrderResponse.OrderItemResponse> items = orderItems
                .stream()
                .map(this::toItemResponse)
                .toList();

        return new OrderResponse(
                order.getId(),
                order.getOrderCode(),
                order.getCustomerId(),
                order.getCreatedBy(),
                order.getChannel(),
                order.getFulfillmentType(),
                order.getStatus(),
                order.getPaymentStatus(),
                order.getRecipientName(),
                order.getRecipientPhone(),
                order.getDeliveryAddress(),
                order.getDeliveryArea(),
                order.getRequestedDeliveryAt(),
                order.getSubtotal(),
                order.getDiscountAmount(),
                order.getDeliveryFee(),
                order.getTotal(),
                order.getCreatedAt(),
                order.getConfirmedAt(),
                order.getCancelledAt(),
                order.getNote(),
                items,
                order.getTrackingToken(),
                order.getRequestedDeliveryUntil(),
                order.getPaymentMethod(),
                order.isDeliveryFailed()
        );
    }

    private OrderResponse.OrderItemResponse toItemResponse(OrderItem item) {
        return new OrderResponse.OrderItemResponse(
                item.getId(),
                item.getProductId(),
                item.getQuantity(),
                item.getUnitPrice(),
                item.getLineTotal()
        );
    }
}
