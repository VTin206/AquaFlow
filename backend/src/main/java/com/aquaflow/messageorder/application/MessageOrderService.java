package com.aquaflow.messageorder.application;

import com.aquaflow.customer.domain.Customer;
import com.aquaflow.customer.order.api.dto.OrderCreateRequest;
import com.aquaflow.customer.order.api.dto.OrderItemRequest;
import com.aquaflow.customer.order.application.OrderService;
import com.aquaflow.customer.order.domain.DeliveryWindow;
import com.aquaflow.customer.order.domain.FulfillmentType;
import com.aquaflow.customer.order.domain.OrderChannel;
import com.aquaflow.customer.repository.CustomerRepository;
import com.aquaflow.inventory.domain.Product;
import com.aquaflow.inventory.repository.ProductRepository;
import com.aquaflow.messageorder.api.MessageOrderDtos.*;
import com.aquaflow.messageorder.domain.*;
import com.aquaflow.messageorder.domain.OrderDraft.Status;
import com.aquaflow.messageorder.repository.*;
import com.aquaflow.shared.address.DeliveryWards;
import com.aquaflow.shared.api.BadRequestException;
import com.aquaflow.shared.api.ConflictException;
import com.aquaflow.shared.api.NotFoundException;
import com.aquaflow.shared.api.RateLimiter;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@Lazy
public class MessageOrderService {
    static final ZoneOffset SHOP_OFFSET = ZoneOffset.ofHours(7);
    private static final Pattern PHONE = Pattern.compile("(?:0|\\+84)\\d{9,10}");
    private static final Pattern VERIFY =
            Pattern.compile("^xac minh\\s+(\\+?\\d{10,13})(?:\\s+(\\d{4,10}))?$");
    private static final Pattern QUOTED = Pattern.compile("“([^”]+)”");
    private static final String SUMMARY_PREFIX = "Nháp #";
    private static final String PARSER_ERROR =
            "Mình chưa xử lý được tin nhắn này. Bạn vui lòng gửi lại thông tin đặt hàng.";
    private static final int ANSWER_PRODUCTS = 8;
    private static final String OFF_TOPIC =
            "Mình chỉ hỗ trợ đặt nước qua tin nhắn. Bạn nhắn sản phẩm và số lượng, ví dụ:"
                    + " “2 Aquafina 500ml”.";

    private final ChatMessageRepository messages;
    private final OrderDraftRepository drafts;
    private final CustomerChannelRepository channels;
    private final CustomerRepository customers;
    private final ProductRepository products;
    private final OrderMessageParser parser;
    private final OrderService orders;
    private final ZaloMessageAdapter zalo;
    private final ZaloPhoneVerification phoneVerification;
    private final RateLimiter smsRequests =
            new RateLimiter(Clock.systemUTC(), Duration.ofMinutes(10), 10_000);

    public MessageOrderService(
            ChatMessageRepository messages,
            OrderDraftRepository drafts,
            CustomerChannelRepository channels,
            CustomerRepository customers,
            ProductRepository products,
            @Qualifier("boundedOrderParser") OrderMessageParser parser,
            OrderService orders,
            ZaloMessageAdapter zalo,
            ZaloPhoneVerification phoneVerification) {
        this.messages = messages;
        this.drafts = drafts;
        this.channels = channels;
        this.customers = customers;
        this.products = products;
        this.parser = parser;
        this.orders = orders;
        this.zalo = zalo;
        this.phoneVerification = phoneVerification;
    }

    public Optional<ManualOrderPreview> previewManualOrder(String content) {
        String text = validateText(content);
        OrderMessageParser.ParsedMessage parsed;
        try {
            parsed = parser.parse(text);
        } catch (RuntimeException exception) {
            return Optional.empty();
        }

        if (!validParserOutput(parsed) || !parsed.itemQuestions().isEmpty()
                || parsed.items().stream().anyMatch(item -> item.action() == OrderMessageParser.ItemAction.REMOVE
                        || item.action() == OrderMessageParser.ItemAction.SUBTRACT)) {
            return Optional.empty();
        }
        if (isEmpty(parsed)) {
            throw new BadRequestException("Không tìm thấy thông tin đặt hàng trong tin nhắn.");
        }

        List<Product> catalog = products.findByActive(true);
        List<ManualOrderItem> items = parsed.items().stream()
                .map(item -> previewItem(catalog, item))
                .toList();
        return Optional.of(new ManualOrderPreview(parsed, items));
    }

    private static ManualOrderItem previewItem(
            List<Product> catalog, OrderMessageParser.RequestedItem item) {
        List<Product> matches = matchProducts(catalog, item.productText());
        if (matches.size() == 1) {
            Product product = matches.getFirst();
            return new ManualOrderItem(
                    item.productText(), item.quantity(), product.getId(), product.getName(), null);
        }

        List<Product> suggestions = matches.isEmpty() ? suggestProducts(catalog, item.productText()) : matches;
        String warning = suggestions.isEmpty()
                ? "Không tìm thấy sản phẩm trong danh mục."
                : "Có sản phẩm phù hợp: " + describeProducts(suggestions) + ". Vui lòng chọn lại.";
        return new ManualOrderItem(item.productText(), item.quantity(), null, null, warning);
    }

    public record ManualOrderPreview(
            OrderMessageParser.ParsedMessage parsed, List<ManualOrderItem> items) {}

    public record ManualOrderItem(
            String productText, int quantity, Long productId, String productName, String warning) {}

    @Transactional
    public List<MessageResponse> sendWebsite(Long userId, String content) {
        Conversation conversation = lockWebsite(userId);
        String text = validateText(content);
        saveMessage(conversation, ChatMessage.Direction.INBOUND, text);
        saveMessage(conversation, ChatMessage.Direction.OUTBOUND, analyze(conversation, text));
        return history(conversation.customerId());
    }

    @Transactional(readOnly = true)
    public List<MessageResponse> websiteHistory(Long userId) {
        return history(customer(userId).getId());
    }

    @Transactional(readOnly = true)
    public List<DraftResponse> websiteDrafts(Long userId) {
        return recentDrafts(Conversation.website(customer(userId))).stream()
                .map(this::draftDto)
                .toList();
    }

    @Transactional
    public List<MessageResponse> receiveZalo(String externalId, String content, String providerId) {
        String text = validateText(content);
        if (externalId == null
                || externalId.isBlank()
                || externalId.length() > 200
                || providerId == null
                || providerId.isBlank()
                || providerId.length() > 200) {
            throw new BadRequestException("Invalid Zalo event");
        }
        var verify = VERIFY.matcher(withoutAccents(text).toLowerCase(Locale.ROOT));
        boolean verifying = verify.matches();
        String storedText = verifying ? "Yêu cầu xác minh số điện thoại" : text;
        if (messages.insertZaloIfNew(externalId, storedText, providerId) == 0) return List.of();

        channels.insertIfAbsent(externalId);
        CustomerChannel channel = channels.findByExternalUserId(externalId).orElseThrow();
        String reply;
        if (verifying) {
            reply =
                    verify.group(2) == null
                            ? startPhoneVerification(channel, verify.group(1))
                            : verifyPhone(channel, verify.group(1), verify.group(2));
        } else {
            reply = routeZalo(Conversation.zalo(channel), text);
        }
        ChatMessage outbound =
                saveMessage(Conversation.zalo(channel), ChatMessage.Direction.OUTBOUND, reply);
        sendAfterCommit(externalId, reply);
        return List.of(messageDto(outbound));
    }

    @Transactional
    public void recordRejectedZaloOrder(String externalId, String content, String providerId) {
        if (messages.insertZaloIfNew(externalId, validateText(content), providerId) == 0) return;
        String reply =
                "Chưa tạo được đơn. Bạn vui lòng kiểm tra sản phẩm và tồn kho, sau đó chỉnh sửa"
                    + " hoặc xác nhận lại.";
        saveMessage(
                new Conversation(MessageChannel.ZALO, null, externalId, null, null),
                ChatMessage.Direction.OUTBOUND,
                reply);
        sendAfterCommit(externalId, reply);
    }

    private String verifyPhone(CustomerChannel channel, String number, String code) {
        String phone = normalizePhone(number);
        String challenge = channel.takeVerificationAttempt(phone, now());
        if (challenge == null || !phoneVerification.verify(challenge, code)) {
            return "Chưa xác minh được số điện thoại.";
        }
        channel.verifyPhone(phone);
        channel.linkCustomer(
                customers.findByPhoneAndActiveTrue(phone).map(Customer::getId).orElse(null));
        return activeDraft(Conversation.zalo(channel))
                .map(
                        draft -> {
                            draft.verifyPhone(phone, channel.getCustomerId());
                            return updateStatusAndSummarize(draft, Conversation.zalo(channel));
                        })
                .orElse("Đã xác minh số điện thoại. Bạn có thể nhắn sản phẩm và số lượng cần đặt.");
    }

    private String startPhoneVerification(CustomerChannel channel, String number) {
        if (!PHONE.matcher(number).matches())
            return "Bạn vui lòng cung cấp số điện thoại Việt Nam hợp lệ.";
        String phone = normalizePhone(number);
        if (!smsRequests.tryAcquire("sender:" + channel.getExternalUserId(), 3)
                || !smsRequests.tryAcquire("phone:" + phone, 3)
                || !smsRequests.tryAcquire("global", 100)) {
            return "Bạn đã yêu cầu mã quá nhiều lần. Vui lòng thử lại sau.";
        }
        var challenge = phoneVerification.begin(phone);
        if (challenge.isEmpty()) return "Chưa gửi được mã xác minh. Bạn vui lòng thử lại sau.";
        channel.startVerification(phone, challenge.get(), now().plusMinutes(10));
        return "Khi nhận mã, nhắn “Xác minh <số điện thoại> <mã>” để hoàn tất.";
    }

    private String routeZalo(Conversation conversation, String text) {
        String command = normalize(text);
        if (!Set.of("xac nhan", "huy", "xem nhap").contains(command))
            return analyze(conversation, text);
        OrderDraft draft = activeDraft(conversation).orElse(null);
        if (draft == null) return "Hiện chưa có bản nháp đang mở.";
        return switch (command) {
            case "huy" -> {
                draft.setStatus(Status.CANCELLED);
                yield "Đã hủy bản nháp #" + draft.getId() + ".";
            }
            case "xac nhan" -> {
                if (draft.getStatus() != Status.READY || draft.getProductQuestions() != null
                        || !missing(draft, conversation).isEmpty()) {
                    yield updateStatusAndSummarize(draft, conversation);
                }
                var order = confirm(draft, conversation, null).order();
                yield "Đã tạo đơn "
                        + order.orderCode()
                        + (order.status() == com.aquaflow.customer.order.domain.OrderStatus.PENDING
                                ? ". Cửa hàng sẽ kiểm tra hàng và xác nhận lại với bạn."
                                : ".");
            }
            default -> updateStatusAndSummarize(draft, conversation);
        };
    }

    private String analyze(Conversation conversation, String text) {
        String command = normalize(text);
        if (command.equals("tu van") || command.startsWith("tu van ")) {
            return consultProducts(command);
        }
        OrderDraft draft = activeDraft(conversation).orElse(null);
        List<Product> catalog = products.findByActive(true);
        var context = parseContext(conversation, draft, catalog);
        OrderMessageParser.ParsedMessage parsed;
        try {
            parsed = parser.parse(text, context);
            if (!validParserOutput(parsed)) return PARSER_ERROR;
        } catch (RuntimeException e) {
            return PARSER_ERROR;
        }

        if (isEmpty(parsed)) {
            // Khách chỉ hỏi: trả lời câu hỏi, không tạo nháp và không giục bổ sung thông tin giao hàng.
            if (!parsed.topics().isEmpty()) return answerQuestions(parsed, catalog);
            if (draft == null) return OFF_TOPIC;
        }
        if (draft == null) {
            draft =
                    drafts.save(
                            new OrderDraft(
                                    conversation.channel(),
                                    conversation.customerId(),
                                    conversation.externalId(),
                                    now().plusHours(24)));
        }
        DeliverySchedule schedule = deliverySchedule(draft, parsed);
        String phone = parsed.invalidPhone() || (blank(parsed.recipientPhone())
                && (command.contains("doi so dien thoai") || command.contains("sua so dien thoai")
                        || command.contains("doi sdt") || command.contains("sua sdt")))
                ? null
                : choose(parsed.recipientPhone(), choose(draft.getRecipientPhone(), conversation.verifiedPhone()));
        phone = phone == null ? null : normalizePhone(phone);
        String area = canonicalWard(parsed.deliveryArea());
        if (!DeliveryWards.contains(area)) {
            String mentioned = wardFromAddress(text);
            if (mentioned != null) area = mentioned;
        }
        if (!DeliveryWards.contains(area) && DeliveryWards.contains(canonicalWard(parsed.deliveryAddress()))) {
            area = canonicalWard(parsed.deliveryAddress());
        }
        String streetAddress = parsed.deliveryAddress();
        if (DeliveryWards.contains(canonicalWard(streetAddress))) streetAddress = null;
        String nextArea = choose(area, draft.getDeliveryArea());
        String previousAddress = Objects.equals(nextArea, draft.getDeliveryArea()) || blank(draft.getDeliveryArea())
                ? draft.getDeliveryAddress() : null;
        draft.updateDetails(
                choose(parsed.recipientName(), draft.getRecipientName()),
                phone,
                choose(streetAddress, previousAddress),
                nextArea,
                schedule.at(),
                schedule.until(),
                choose(parsed.note(), draft.getNote()),
                phone != null && phone.equals(conversation.verifiedPhone()));

        Integer stairFloor = parsed.stairFloor();
        if (stairFloor == null && (command.contains("thang bo") || command.contains("khong co thang may"))) {
            var floor = Pattern.compile("\\btang (\\d{1,2})\\b").matcher(command);
            if (floor.find() && Integer.parseInt(floor.group(1)) <= 30) stairFloor = Integer.parseInt(floor.group(1));
        }
        if (stairFloor != null) {
            draft.setStairFloor(stairFloor);
            saveQuestions(draft, openQuestions(draft).stream()
                    .filter(question -> !question.equals(OrderMessageParser.STAIR_FLOOR_QUESTION))
                    .toList());
        }

        boolean replace = parsed.replaceItems() || command.startsWith("sua san pham ")
                || command.contains("chi giu ") || command.startsWith("chi lay ");
        boolean add = command.startsWith("them ") || command.startsWith("cho them ")
                || command.startsWith("lay them ") || command.startsWith("mua them ");
        List<String> questions = new ArrayList<>(parsed.itemQuestions());
        if (parsed.items().isEmpty() && (replace || add || command.startsWith("bo ") || command.startsWith("bot "))) {
            questions.add("Bạn vui lòng ghi rõ sản phẩm và số lượng cần thay đổi.");
        }
        if (!parsed.items().isEmpty() || !questions.isEmpty()) {
            boolean hasRetainedItems = parsed.items().stream().anyMatch(
                    item -> item.action() == OrderMessageParser.ItemAction.SET
                            || item.action() == OrderMessageParser.ItemAction.ADD);
            // Nháp chưa có gì và chỉ có một câu hỏi: khách nhắn sản phẩm nào thì đó là câu trả lời, trừ khi nói "thêm".
            boolean answersOnlyQuestion = draft.getItems().isEmpty() && openQuestions(draft).size() == 1 && !add
                    && parsed.items().stream().noneMatch(
                            item -> item.action() == OrderMessageParser.ItemAction.ADD);
            resolveItems(draft, catalog, context, parsed.items(),
                    (replace || answersOnlyQuestion) && hasRetainedItems, add, questions);
        }
        String reply = updateStatusAndSummarize(draft, conversation);
        drafts.save(draft);
        // Vừa đặt vừa hỏi: trả lời câu hỏi về sản phẩm trước, rồi mới tới tình trạng nháp.
        if (parsed.topics().stream().anyMatch(topic -> topic != OrderMessageParser.Topic.OTHER)) {
            reply = answerQuestions(parsed, catalog) + "\n" + reply;
        }
        return schedule.invalid() ? "Khung giờ giao chưa hợp lệ. Bạn vui lòng gửi lại giờ bắt đầu và kết thúc. " + reply : reply;
    }

    /** Ngữ cảnh gửi kèm cho bộ phân tích. Không đưa tên, số điện thoại hay địa chỉ trong nháp vào đây. */
    private OrderMessageParser.ParseContext parseContext(
            Conversation conversation, OrderDraft draft, List<Product> catalog) {
        return new OrderMessageParser.ParseContext(
                catalog.stream()
                        .map(product -> new OrderMessageParser.CatalogProduct(
                                product.getId(), product.getName(), product.getUnit()))
                        .toList(),
                draft == null ? List.of() : draft.getItems().stream()
                        .map(item -> new OrderMessageParser.DraftLine(item.getProductId(), item.getQuantity()))
                        .toList(),
                draft == null ? List.of() : openQuestions(draft),
                lastShopMessage(conversation));
    }

    /** Tin cửa hàng gửi gần nhất trong 24 giờ, trừ bản tóm tắt nháp trên Zalo vì có tên và địa chỉ. */
    private String lastShopMessage(Conversation conversation) {
        var last = conversation.channel() == MessageChannel.WEBSITE
                ? messages.findFirstByChannelAndCustomerIdAndDirectionOrderByIdDesc(
                        conversation.channel(), conversation.customerId(), ChatMessage.Direction.OUTBOUND)
                : messages.findFirstByChannelAndExternalUserIdAndDirectionOrderByIdDesc(
                        conversation.channel(), conversation.externalId(), ChatMessage.Direction.OUTBOUND);
        return last.filter(message -> message.getCreatedAt().isAfter(now().minusHours(24)))
                .map(ChatMessage::getContent)
                .filter(content -> !content.startsWith(SUMMARY_PREFIX))
                .orElse(null);
    }

    /** Retain partial times independently from dates, including across separate chat messages. */
    private DeliverySchedule deliverySchedule(OrderDraft draft, OrderMessageParser.ParsedMessage parsed) {
        OffsetDateTime previousAt = draft.getRequestedDeliveryAt();
        OffsetDateTime at = parsed.requestedAt() == null ? previousAt : parsed.requestedAt();
        OffsetDateTime until = parsed.requestedAt() == null
                ? draft.getRequestedDeliveryUntil() : parsed.requestedUntil();
        LocalTime start = parsed.startTime();
        LocalTime end = parsed.endTime();

        if (start == null && parsed.requestedAt() != null && parsed.requestedUntil() == null
                && at.withOffsetSameInstant(SHOP_OFFSET).toLocalTime().equals(LocalTime.MIDNIGHT)) {
            start = draft.getPendingStartTime();
            end = draft.getPendingEndTime();
            if (start == null && previousAt != null
                    && !previousAt.withOffsetSameInstant(SHOP_OFFSET).toLocalTime().equals(LocalTime.MIDNIGHT)) {
                start = previousAt.withOffsetSameInstant(SHOP_OFFSET).toLocalTime();
                end = draft.getRequestedDeliveryUntil() == null ? null
                        : draft.getRequestedDeliveryUntil().withOffsetSameInstant(SHOP_OFFSET).toLocalTime();
            }
        }

        if (start != null && at != null) {
            var day = at.withOffsetSameInstant(SHOP_OFFSET).toLocalDate();
            at = day.atTime(start).atOffset(SHOP_OFFSET);
            until = end == null ? null : day.atTime(end).atOffset(SHOP_OFFSET);
        }

        boolean invalid = parsed.invalidTime()
                || (end != null && (start == null || !end.isAfter(start)
                        || Duration.between(start, end).compareTo(DeliveryWindow.MAX_LENGTH) > 0))
                || !DeliveryWindow.isValid(at, until);
        if (invalid) {
            at = at == null ? null : at.withOffsetSameInstant(SHOP_OFFSET).toLocalDate()
                    .atStartOfDay().atOffset(SHOP_OFFSET);
            until = null;
            draft.setPendingDeliveryTimes(null, null);
        } else if (start != null && at == null) {
            draft.setPendingDeliveryTimes(start, end);
        } else if (at != null) {
            draft.setPendingDeliveryTimes(null, null);
        }
        return new DeliverySchedule(at, until, invalid);
    }

    private record DeliverySchedule(OffsetDateTime at, OffsetDateTime until, boolean invalid) {}

    private void resolveItems(
            OrderDraft draft, List<Product> catalog, OrderMessageParser.ParseContext context,
            List<OrderMessageParser.RequestedItem> requested,
            boolean replace, boolean add, List<String> questions) {
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        // Câu hỏi từ các tin trước. Câu nào khách vừa trả lời thì được đóng, không hỏi lại.
        List<String> open = new ArrayList<>(openQuestions(draft));
        if (replace) {
            open.removeIf(question -> !question.equals(OrderMessageParser.STAIR_FLOOR_QUESTION));
        } else {
            draft.getItems().forEach(item -> quantities.put(item.getProductId(), item.getQuantity()));
        }
        for (String question : questions) closeQuestion(open, catalog, askedProducts(catalog, question));
        Set<Long> touched = new HashSet<>();
        for (var item : requested) {
            // An explicit replacement already excludes the products the customer asked to remove.
            if (replace && item.action() == OrderMessageParser.ItemAction.REMOVE) continue;
            List<Product> matches = findProducts(catalog, item, context);
            if (item.action() == OrderMessageParser.ItemAction.REMOVE
                    || item.action() == OrderMessageParser.ItemAction.SUBTRACT) {
                List<Product> inDraft = matches.stream()
                        .filter(product -> quantities.containsKey(product.getId())).toList();
                if (!inDraft.isEmpty()) {
                    matches = inDraft;
                } else if (item.action() == OrderMessageParser.ItemAction.REMOVE
                        && (closeQuestion(open, catalog, matches) || closeQuestion(open, item.productText()))) {
                    // Khách bỏ món cửa hàng còn đang hỏi, món này chưa vào nháp nên không có gì để xóa.
                    continue;
                }
            }
            if (matches.isEmpty()) {
                List<Product> suggestions = suggestProducts(catalog, item.productText());
                closeQuestion(open, catalog, suggestions);
                if (suggestions.isEmpty()) {
                    questions.add("Chưa tìm thấy “" + item.productText() + "” (" + quantityLabel(item)
                            + ") trong danh mục.");
                } else {
                    questions.add("Có phải bạn muốn " + item.quantity() + " sản phẩm sau? "
                            + describeProducts(suggestions) + ". Vui lòng chọn loại và dung tích.");
                }
            } else if (matches.size() > 1) {
                closeQuestion(open, catalog, matches);
                questions.add("Có nhiều sản phẩm phù hợp với “" + item.productText() + "” ("
                        + quantityLabel(item) + "): "
                        + describeProducts(matches) + ". Vui lòng chọn loại và dung tích.");
            } else {
                Product product = matches.getFirst();
                Long id = product.getId();
                var action = item.action();
                if (add && requested.size() == 1 && action == OrderMessageParser.ItemAction.SET && !replace) {
                    action = OrderMessageParser.ItemAction.ADD;
                }
                int previous = quantities.getOrDefault(id, 0);
                int quantity = switch (action) {
                    case SET -> item.quantity();
                    case ADD -> previous + item.quantity();
                    case SUBTRACT -> previous - item.quantity();
                    case REMOVE -> 0;
                };
                if (action == OrderMessageParser.ItemAction.SET && touched.contains(id)) {
                    questions.add("Có nhiều số lượng cho “" + product.getName() + "”. Vui lòng kiểm tra lại.");
                    continue;
                }
                if (quantity < 0 || quantity > 1000
                        || (previous == 0 && (action == OrderMessageParser.ItemAction.REMOVE
                                || action == OrderMessageParser.ItemAction.SUBTRACT))) {
                    questions.add("Số lượng thay đổi của “" + product.getName() + "” chưa hợp lệ.");
                    continue;
                }
                if (quantity == 0) quantities.remove(id);
                else quantities.put(id, quantity);
                touched.add(id);
                closeQuestion(open, catalog, matches);
            }
        }
        if (!touched.isEmpty()) {
            // Câu không gắn với sản phẩm đang bán ("Chưa tìm thấy...") chỉ cần khách biết, không chặn đơn mãi.
            open.removeIf(question -> !question.equals(OrderMessageParser.STAIR_FLOOR_QUESTION)
                    && askedProducts(catalog, question).isEmpty());
        }
        questions.addAll(open);
        if (quantities.size() > OrderMessageParser.MAX_ITEMS) {
            questions.add("Mỗi đơn nháp hỗ trợ tối đa " + OrderMessageParser.MAX_ITEMS + " sản phẩm. Vui lòng chia đơn.");
        } else {
            draft.replaceItems(quantities.entrySet().stream()
                    .map(entry -> new OrderDraftItem(entry.getKey(), entry.getValue()))
                    .toList());
        }
        saveQuestions(draft, questions);
    }

    private static List<String> openQuestions(OrderDraft draft) {
        return draft.getProductQuestions() == null ? List.of() : draft.getProductQuestions().lines().toList();
    }

    private static void saveQuestions(OrderDraft draft, List<String> questions) {
        draft.setProductQuestions(questions.isEmpty() ? null : String.join("\n", new LinkedHashSet<>(questions)));
    }

    /**
     * Ưu tiên tên khách viết. Chỉ dùng sản phẩm bộ phân tích chọn khi tên đó không chỉ ra đúng một sản
     * phẩm. Khách viết tên chung mà bộ phân tích tự chọn một loại chưa từng được nhắc tới thì vẫn hỏi lại.
     */
    private static List<Product> findProducts(
            List<Product> catalog, OrderMessageParser.RequestedItem item, OrderMessageParser.ParseContext context) {
        List<Product> byName = matchProducts(catalog, item.productText());
        if (byName.size() == 1) return byName;
        List<Product> byId = catalog.stream()
                .filter(product -> item.productIds().contains(product.getId())).toList();
        if (byId.isEmpty()) return byName;
        boolean guessed = byId.size() == 1 && !byName.isEmpty() && !mentioned(byId.getFirst(), context);
        return guessed ? byName : byId;
    }

    private static boolean mentioned(Product product, OrderMessageParser.ParseContext context) {
        return context.draftItems().stream().anyMatch(line -> line.productId() == product.getId())
                || context.openQuestions().stream().anyMatch(question -> question.contains(product.getName()))
                || (context.lastShopMessage() != null && context.lastShopMessage().contains(product.getName()));
    }

    /** Các sản phẩm đang bán mà một câu hỏi nhắc tới; rỗng nếu câu hỏi không gắn với sản phẩm nào. */
    private static List<Product> askedProducts(List<Product> catalog, String question) {
        var quoted = QUOTED.matcher(question);
        List<Product> byName = quoted.find() ? matchProducts(catalog, quoted.group(1)) : List.of();
        return !byName.isEmpty() ? byName
                : catalog.stream().filter(product -> question.contains(product.getName())).toList();
    }

    /** Đóng một câu hỏi có nhắc tới tất cả sản phẩm này; nhiều câu cùng khớp thì đóng câu cụ thể nhất. */
    private static boolean closeQuestion(List<String> open, List<Product> catalog, List<Product> answer) {
        if (answer.isEmpty()) return false;
        return open.stream()
                .filter(question -> askedProducts(catalog, question).containsAll(answer))
                .min(Comparator.comparingInt(question -> askedProducts(catalog, question).size()))
                .map(open::remove)
                .orElse(false);
    }

    private static boolean closeQuestion(List<String> open, String productText) {
        return open.removeIf(question -> {
            var quoted = QUOTED.matcher(question);
            return quoted.find() && normalize(quoted.group(1)).equals(normalize(productText));
        });
    }

    private static String quantityLabel(OrderMessageParser.RequestedItem item) {
        return switch (item.action()) {
            case SET -> "số lượng " + item.quantity();
            case ADD -> "thêm " + item.quantity();
            case SUBTRACT -> "bớt " + item.quantity();
            case REMOVE -> "bỏ hẳn";
        };
    }

    private static List<Product> matchProducts(List<Product> catalog, String productText) {
        String term = normalizeProduct(productText);
        if (term.isBlank()) {
            return List.of();
        }

        List<Product> exact = catalog.stream()
                .filter(product -> normalizeProduct(product.getName()).equals(term)
                        || normalize(product.getSku()).equals(term))
                .toList();
        if (!exact.isEmpty()) {
            return exact;
        }

        String phrase = " " + term + " ";
        return catalog.stream()
                .filter(product -> (" " + normalizeProduct(product.getName()) + " ").contains(phrase))
                .toList();
    }

    /** Nearby spellings only generate suggestions. The customer must confirm the exact product. */
    private static List<Product> suggestProducts(List<Product> catalog, String productText) {
        String term = normalizeProduct(productText);
        if (term.isBlank()) return List.of();
        List<String> words = List.of(term.split(" "));
        return catalog.stream().filter(product -> {
            String brand = product.getBrand() == null ? "" : normalizeProduct(product.getBrand());
            Set<String> candidates = new HashSet<>(Arrays.asList(
                    (normalizeProduct(product.getName()) + " " + brand).split(" ")));
            return words.stream().allMatch(word -> candidates.contains(word)
                    || candidates.stream().anyMatch(candidate -> oneEditAway(word, candidate)));
        }).sorted(Comparator.comparing(Product::getName)).limit(5).toList();
    }

    private static boolean oneEditAway(String first, String second) {
        if (Math.min(first.length(), second.length()) < 5
                || !first.matches("[a-z]+") || !second.matches("[a-z]+")
                || Math.abs(first.length() - second.length()) > 1) return false;
        if (first.length() > second.length()) return oneEditAway(second, first);
        int index = 0;
        while (index < first.length() && first.charAt(index) == second.charAt(index)) index++;
        if (index == first.length()) return second.length() == first.length() + 1;
        if (first.length() == second.length()) {
            return first.substring(index + 1).equals(second.substring(index + 1))
                    || (index + 1 < first.length()
                    && first.charAt(index) == second.charAt(index + 1)
                    && first.charAt(index + 1) == second.charAt(index)
                    && first.substring(index + 2).equals(second.substring(index + 2)));
        }
        return first.substring(index).equals(second.substring(index + 1));
    }

    private static String describeProducts(List<Product> products) {
        return describeProducts(products, 5);
    }

    private static String describeProducts(List<Product> products, int limit) {
        return products.stream().limit(limit)
                .map(product -> product.getName() + " – " + money(product.getSalePrice()) + "/" + product.getUnit())
                .collect(Collectors.joining("; "));
    }

    private static String money(BigDecimal amount) {
        return java.text.NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")).format(amount) + " ₫";
    }

    /** Trả lời câu hỏi về thương hiệu, loại nước và giá bằng danh mục đang bán. Chuyện khác thì hướng dẫn chung. */
    private static String answerQuestions(OrderMessageParser.ParsedMessage parsed, List<Product> catalog) {
        List<String> answers = new ArrayList<>();
        if (parsed.topics().contains(OrderMessageParser.Topic.PRODUCTS)) {
            answers.add(productsAnswer(catalog, parsed.askedProductIds()));
        }
        // Câu trả lời chung về sản phẩm đã nêu đủ thương hiệu, không nhắc lại lần nữa.
        if (parsed.topics().contains(OrderMessageParser.Topic.BRANDS)
                && (answers.isEmpty() || !parsed.askedProductIds().isEmpty())) {
            answers.add(brandsAnswer(catalog));
        }
        return answers.isEmpty() ? OFF_TOPIC : String.join("\n", answers);
    }

    private static String brands(List<Product> catalog) {
        return catalog.stream().map(Product::getBrand).filter(brand -> !blank(brand)).map(String::trim)
                .distinct().sorted(String.CASE_INSENSITIVE_ORDER).collect(Collectors.joining(", "));
    }

    private static String brandsAnswer(List<Product> catalog) {
        String brands = brands(catalog);
        return brands.isEmpty() ? productsAnswer(catalog, List.of())
                : "Cửa hàng đang có các thương hiệu: " + brands + ". Bạn muốn xem loại của thương hiệu nào?";
    }

    private static String productsAnswer(List<Product> catalog, List<Long> askedIds) {
        if (catalog.isEmpty()) return "Danh mục hiện chưa có sản phẩm đang bán.";
        List<Product> asked = catalog.stream().filter(product -> askedIds.contains(product.getId())).toList();
        if (!asked.isEmpty()) {
            int more = asked.size() - ANSWER_PRODUCTS;
            return "Cửa hàng có: " + describeProducts(asked, ANSWER_PRODUCTS)
                    + (more > 0 ? " và " + more + " loại khác" : "") + ". Bạn muốn đặt loại nào và cần bao nhiêu?";
        }
        String categories = catalog.stream().map(Product::getCategory).filter(Objects::nonNull)
                .map(category -> category.getName()).distinct().collect(Collectors.joining(", "));
        String brands = brands(catalog);
        // Mỗi thương hiệu một sản phẩm để khách thấy đủ lựa chọn, danh mục dài cũng không thành một bức tường chữ.
        Map<String, Product> examples = new LinkedHashMap<>();
        catalog.forEach(product -> examples.putIfAbsent(Objects.toString(product.getBrand(), ""), product));
        return "Cửa hàng đang bán " + catalog.size() + " sản phẩm"
                + (categories.isEmpty() ? "" : " (" + categories + ")")
                + (brands.isEmpty() ? "" : " của " + brands)
                + ". Ví dụ: " + describeProducts(List.copyOf(examples.values()))
                + ". Bạn muốn xem thương hiệu hay dung tích nào?";
    }

    private String consultProducts(String command) {
        List<Product> catalog = products.findByActive(true);
        if (catalog.isEmpty()) return "Danh mục hiện chưa có sản phẩm đang bán.";
        String query = command.equals("tu van") ? "" : command.substring("tu van ".length()).trim();
        List<Product> suggestions = query.isBlank() || query.equals("san pham") ? catalog
                : matchProducts(catalog, query);
        if (suggestions.isEmpty()) suggestions = suggestProducts(catalog, query);
        if (suggestions.isEmpty()) {
            return "Bạn muốn tìm nước bình 19–20L hay nước chai/thùng? Hãy cho mình biết thương hiệu hoặc dung tích.";
        }
        return "Mình có thể gợi ý theo danh mục hiện tại: " + describeProducts(suggestions)
                + ". Bạn muốn loại nào và cần bao nhiêu?";
    }

    private String updateStatusAndSummarize(OrderDraft draft, Conversation conversation) {
        List<String> missing = missing(draft, conversation);
        boolean ready = missing.isEmpty() && draft.getProductQuestions() == null;
        draft.setStatus(ready ? Status.READY : Status.NEEDS_INFO);
        if (!ready) {
            String questions =
                    draft.getProductQuestions() == null
                            ? ""
                            : draft.getProductQuestions()
                                    + " Bạn chỉ cần trả lời phần này, không cần nhắn lại cả đơn. Không"
                                    + " lấy nữa thì nhắn “bỏ” kèm tên sản phẩm. ";
            return questions
                    + (missing.isEmpty()
                            ? ""
                            : "Bạn vui lòng bổ sung: " + String.join(", ", missing) + ".");
        }
        if (conversation.channel() == MessageChannel.WEBSITE) {
            return "Đơn nháp #"
                    + draft.getId()
                    + " đã sẵn sàng. Bạn hãy kiểm tra và xác nhận trong phần tóm tắt.";
        }
        DraftResponse summary = draftDto(draft);
        String lines =
                String.join(
                        ", ",
                        summary.items().stream()
                                .map(item -> item.quantity() + " × " + item.productName())
                                .toList());
        return SUMMARY_PREFIX
                + draft.getId()
                + ": "
                + lines
                + ". Tạm tính "
                + summary.subtotal().toPlainString()
                + " ₫, phí giao "
                + summary.deliveryFee().toPlainString()
                + " ₫, tổng "
                + summary.total().toPlainString()
                + " ₫ (phí giao chưa gồm thang bộ, nhà đi thang bộ vui lòng báo cửa hàng). Giao cho "
                + draft.getRecipientName()
                + " tại "
                + draft.getDeliveryAddress()
                + ", "
                + draft.getDeliveryArea()
                + ". Giờ giao "
                + localDateTime(draft.getRequestedDeliveryAt())
                + (draft.getRequestedDeliveryUntil() == null
                        ? ""
                        : " đến " + localDateTime(draft.getRequestedDeliveryUntil()))
                + ". Nhắn “Xác nhận”, “Hủy” hoặc “Sửa sản phẩm: 2 Tên sản phẩm”.";
    }

    @Transactional(readOnly = true)
    public DraftResponse getWebsiteDraft(Long id, Long userId) {
        Conversation conversation = Conversation.website(customer(userId));
        return draftDto(
                drafts.findDetails(id)
                        .filter(draft -> owns(draft, conversation))
                        .orElseThrow(MessageOrderService::draftNotFound));
    }

    @Transactional
    public DraftResponse updateWebsiteDraft(Long id, Long userId, UpdateDraftRequest request) {
        Conversation conversation = lockWebsite(userId);
        OrderDraft draft = lockOwned(id, conversation);
        ensureEditable(draft);
        if (!DeliveryWindow.isValid(
                request.requestedDeliveryAt(), request.requestedDeliveryUntil())) {
            throw new BadRequestException("Khung giờ giao không hợp lệ");
        }
        if (!blank(request.deliveryArea()) && !DeliveryWards.contains(request.deliveryArea())) {
            throw new BadRequestException("Phường/xã chưa được hỗ trợ giao hàng");
        }
        Set<Long> seen = new HashSet<>();
        List<OrderDraftItem> items = new ArrayList<>();
        for (var item : request.items()) {
            if (!seen.add(item.productId()))
                throw new BadRequestException("Sản phẩm bị trùng trong bản nháp");
            Product product =
                    products.findById(item.productId())
                            .filter(Product::isActive)
                            .orElseThrow(
                                    () ->
                                            new BadRequestException(
                                                    "Sản phẩm không tồn tại hoặc đã ngừng bán"));
            items.add(new OrderDraftItem(product.getId(), item.quantity()));
        }
        draft.replaceItems(items);
        if (request.stairFloor() != null) draft.setStairFloor(request.stairFloor());
        draft.setProductQuestions(null);
        if (request.requestedDeliveryAt() != null || draft.getRequestedDeliveryAt() != null) {
            draft.setPendingDeliveryTimes(null, null);
        }
        draft.updateDetails(
                trim(request.recipientName()),
                normalizePhone(request.recipientPhone()),
                trim(request.deliveryAddress()),
                trim(request.deliveryArea()),
                request.requestedDeliveryAt(),
                request.requestedDeliveryUntil(),
                trim(request.note()),
                false);
        draft.setStatus(missing(draft, conversation).isEmpty() ? Status.READY : Status.NEEDS_INFO);
        return draftDto(draft);
    }

    @Transactional
    public ConfirmResponse confirmWebsiteDraft(Long id, Long userId, ConfirmDraftRequest review) {
        Conversation conversation = lockWebsite(userId);
        return confirm(lockOwned(id, conversation), conversation, review);
    }

    private ConfirmResponse confirm(
            OrderDraft draft, Conversation conversation, ConfirmDraftRequest review) {
        if (draft.getStatus() == Status.CONFIRMED) {
            var existing =
                    orders.findById(draft.getConfirmedOrderId())
                            .orElseThrow(MessageOrderService::draftNotFound);
            return new ConfirmResponse(draftDto(draft), existing);
        }
        ensureEditable(draft);
        if (draft.getStatus() != Status.READY || draft.getProductQuestions() != null
                        || !missing(draft, conversation).isEmpty()) {
            throw new ConflictException("Đơn nháp cần bổ sung thông tin trước khi xác nhận");
        }
        List<OrderItemRequest> items =
                draft.getItems().stream()
                        .map(item -> new OrderItemRequest(item.getProductId(), item.getQuantity()))
                        .toList();
        Long customerId = conversation.customerId();
        if (conversation.channel() == MessageChannel.ZALO && customerId != null) {
            Customer linked =
                    customers
                            .findByIdAndActiveTrue(customerId)
                            .orElseThrow(MessageOrderService::draftNotFound);
            if (!Objects.equals(linked.getPhone(), conversation.verifiedPhone())) {
                throw new ConflictException(
                        "Số điện thoại liên kết đã thay đổi. Vui lòng xác minh lại.");
            }
        }
        DraftResponse priced = draftDto(draft);
        BigDecimal subtotal = priced.subtotal();
        BigDecimal total = priced.total();
        if (review != null
                && (!review.updatedAt().isEqual(draft.getUpdatedAt())
                        || review.subtotal().compareTo(subtotal) != 0
                        || (review.total() != null && review.total().compareTo(total) != 0))) {
            throw new ConflictException(
                    "Bản nháp, giá hoặc phí giao đã thay đổi. Vui lòng tải lại và kiểm tra trước khi"
                        + " xác nhận.");
        }
        var request =
                new OrderCreateRequest(
                        customerId,
                        OrderChannel.MESSAGE,
                        FulfillmentType.DELIVERY,
                        draft.getRecipientName(),
                        draft.getRecipientPhone(),
                        draft.getDeliveryAddress(),
                        draft.getDeliveryArea(),
                        draft.getRequestedDeliveryAt(),
                        items,
                        draft.getNote(),
                        draft.getStairFloor(),
                        total,
                        draft.getRequestedDeliveryUntil(),
                        null);
        var order =
                orders.createForConfirmedMessageDraft(request, customerId, conversation.userId());
        draft.confirm(order.id());
        return new ConfirmResponse(draftDto(draft), order);
    }

    @Transactional
    public DraftResponse cancelWebsiteDraft(Long id, Long userId) {
        OrderDraft draft = lockOwned(id, lockWebsite(userId));
        ensureEditable(draft);
        draft.setStatus(Status.CANCELLED);
        return draftDto(draft);
    }

    private OrderDraft lockOwned(Long id, Conversation conversation) {
        return drafts.lockById(id)
                .filter(draft -> owns(draft, conversation))
                .orElseThrow(MessageOrderService::draftNotFound);
    }

    private boolean owns(OrderDraft draft, Conversation conversation) {
        return draft.getChannel() == conversation.channel()
                && (conversation.channel() == MessageChannel.WEBSITE
                        ? Objects.equals(draft.getCustomerId(), conversation.customerId())
                        : Objects.equals(draft.getExternalUserId(), conversation.externalId()));
    }

    private Optional<OrderDraft> activeDraft(Conversation conversation) {
        return recentDrafts(conversation).stream()
                .filter(this::editable)
                .findFirst()
                .flatMap(draft -> drafts.lockById(draft.getId()))
                .filter(this::editable);
    }

    private List<OrderDraft> recentDrafts(Conversation conversation) {
        return conversation.channel() == MessageChannel.WEBSITE
                ? drafts.findTop20ByChannelAndCustomerIdOrderByCreatedAtDesc(
                        conversation.channel(), conversation.customerId())
                : drafts.findTop20ByChannelAndExternalUserIdOrderByCreatedAtDesc(
                        conversation.channel(), conversation.externalId());
    }

    private boolean editable(OrderDraft draft) {
        return draft.getExpiresAt().isAfter(now())
                && (draft.getStatus() == Status.READY || draft.getStatus() == Status.NEEDS_INFO);
    }

    private void ensureEditable(OrderDraft draft) {
        if (!editable(draft)) throw new ConflictException("Đơn nháp đã hết hạn hoặc đã đóng");
    }

    private List<String> missing(OrderDraft draft, Conversation conversation) {
        List<String> missing = new ArrayList<>();
        if (draft.getItems().isEmpty()) missing.add("sản phẩm và số lượng");
        if (blank(draft.getRecipientName())) missing.add("tên người nhận");
        if (blank(draft.getRecipientPhone()) || !PHONE.matcher(draft.getRecipientPhone()).matches())
            missing.add("số điện thoại hợp lệ");
        if (blank(draft.getDeliveryAddress())) missing.add("địa chỉ giao hàng");
        if (!DeliveryWards.contains(draft.getDeliveryArea())) missing.add("phường/xã giao hàng");
        var at = draft.getRequestedDeliveryAt();
        if (at == null) {
            missing.add(draft.getPendingStartTime() == null ? "ngày và giờ giao" : "ngày giao");
        } else if (!DeliveryWindow.isValid(at, draft.getRequestedDeliveryUntil())) {
            missing.add("khung giờ giao hợp lệ");
        } else if (draft.getRequestedDeliveryUntil() == null
                && at.withOffsetSameInstant(SHOP_OFFSET).toLocalTime().equals(LocalTime.MIDNIGHT)) {
            missing.add("khung giờ giao (chỉ có ngày chưa đủ)");
        } else if (at.isBefore(now())) {
            missing.add("ngày và giờ giao trong tương lai");
        }
        if (conversation.channel() == MessageChannel.ZALO
                && (conversation.verifiedPhone() == null
                        || !conversation.verifiedPhone().equals(draft.getRecipientPhone()))) {
            missing.add(
                    "xác minh số điện thoại Zalo (nhắn “Xác minh <số điện thoại>” để yêu cầu mã)");
        }
        return missing;
    }

    private DraftResponse draftDto(OrderDraft draft) {
        List<DraftItem> lines = new ArrayList<>();
        for (var item : draft.getItems()) {
            products.findById(item.getProductId())
                    .ifPresent(
                            product ->
                                    lines.add(
                                            new DraftItem(
                                                    product.getId(),
                                                    product.getName(),
                                                    item.getQuantity(),
                                                    product.getSalePrice(),
                                                    product.getSalePrice()
                                                            .multiply(
                                                                    BigDecimal.valueOf(
                                                                            item.getQuantity())))));
        }
        BigDecimal subtotal =
                lines.stream().map(DraftItem::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        // Đơn chat giao tận nơi tính phí như đơn web: theo số bình, số bình phải vác và số tầng.
        BigDecimal deliveryFee =
                orders.deliveryFeeFor(
                        draft.getItems().stream()
                                .map(item -> new OrderItemRequest(item.getProductId(), item.getQuantity()))
                                .toList(),
                        draft.getStairFloor());
        Status status = draft.getStatus();
        if ((status == Status.READY || status == Status.NEEDS_INFO)
                && !draft.getExpiresAt().isAfter(now())) status = Status.EXPIRED;
        List<String> questions =
                draft.getProductQuestions() == null
                        ? List.of()
                        : draft.getProductQuestions().lines().toList();
        Conversation conversation =
                new Conversation(
                        draft.getChannel(),
                        draft.getCustomerId(),
                        draft.getExternalUserId(),
                        draft.isPhoneVerified() ? draft.getRecipientPhone() : null,
                        null);
        List<String> missing = missing(draft, conversation);
        if (status == Status.READY && (!missing.isEmpty() || !questions.isEmpty())) {
            status = Status.NEEDS_INFO;
        }
        return new DraftResponse(
                draft.getId(),
                draft.getChannel().name(),
                status.name(),
                draft.getRecipientName(),
                draft.getRecipientPhone(),
                draft.getDeliveryAddress(),
                draft.getDeliveryArea(),
                draft.getRequestedDeliveryAt(),
                draft.getRequestedDeliveryUntil(),
                draft.getNote(),
                draft.isPhoneVerified(),
                draft.getConfirmedOrderId(),
                draft.getExpiresAt(),
                draft.getUpdatedAt(),
                lines,
                subtotal,
                missing,
                questions,
                draft.getStairFloor(),
                deliveryFee,
                subtotal.add(deliveryFee));
    }

    private List<MessageResponse> history(Long customerId) {
        return messages
                .findTop100ByChannelAndCustomerIdOrderByIdDesc(MessageChannel.WEBSITE, customerId)
                .reversed()
                .stream()
                .map(this::messageDto)
                .toList();
    }

    private ChatMessage saveMessage(
            Conversation conversation, ChatMessage.Direction direction, String text) {
        return messages.save(
                new ChatMessage(
                        conversation.channel(),
                        conversation.customerId(),
                        conversation.externalId(),
                        direction,
                        text,
                        null));
    }

    private MessageResponse messageDto(ChatMessage message) {
        return new MessageResponse(
                message.getId(),
                message.getDirection().name(),
                message.getContent(),
                message.getCreatedAt());
    }

    private void sendAfterCommit(String externalId, String reply) {
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        zalo.sendText(externalId, reply);
                    }
                });
    }

    private Customer customer(Long userId) {
        return customers
                .findByUserIdAndActiveTrue(userId)
                .orElseThrow(MessageOrderService::draftNotFound);
    }

    private Conversation lockWebsite(Long userId) {
        Long customerId = customer(userId).getId();
        return Conversation.website(
                customers
                        .lockActiveById(customerId)
                        .orElseThrow(MessageOrderService::draftNotFound));
    }

    private static NotFoundException draftNotFound() {
        return new NotFoundException("Draft not found");
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(SHOP_OFFSET);
    }

    private String localDateTime(OffsetDateTime value) {
        return value.withOffsetSameInstant(SHOP_OFFSET)
                .toLocalDateTime()
                .toString()
                .replace('T', ' ');
    }

    private static String trim(String value) {
        return blank(value) ? null : value.trim();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String choose(String next, String previous) {
        return blank(next) ? previous : next.trim();
    }

    private static String normalizePhone(String value) {
        return value != null && value.startsWith("+84") ? "0" + value.substring(3) : trim(value);
    }

    private static String withoutAccents(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd')
                .replace('Đ', 'D');
    }

    private static String normalize(String text) {
        return withoutAccents(text).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static String normalizeProduct(String text) {
        return normalize(text)
                .replaceAll("\\b(thung|chai|binh|hop|loc|nuoc)\\b", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String canonicalWard(String input) {
        if (blank(input)) return null;
        String name = normalize(input)
                .replaceFirst("\\s+(?:thanh pho ho chi minh|tp ho chi minh|ho chi minh|tp hcm|tphcm|hcm)$", "");
        return DeliveryWards.ALL.stream()
                .filter(ward -> normalize(ward).equals(name)
                        || normalize(ward).replaceFirst("^(phuong|xa) ", "").equals(name))
                .findFirst().orElse(input);
    }

    private static String wardFromAddress(String text) {
        String[] parts = text.split("[,;\\n]");
        for (int index = parts.length - 1; index >= 0; index--) {
            String ward = canonicalWard(parts[index]);
            if (DeliveryWards.contains(ward)) return ward;
        }
        return null;
    }

    private static String validateText(String input) {
        if (blank(input) || input.length() > 2000 || input.indexOf(0) >= 0)
            throw new BadRequestException("Tin nhắn cần có từ 1 đến 2000 ký tự hợp lệ");
        return input.trim();
    }

    private static boolean bounded(String value, int max) {
        return value == null || (value.length() <= max && value.indexOf(0) < 0);
    }

    /** Tin không có thông tin đặt hàng nào (ví dụ hỏi giờ mở cửa). */
    private static boolean isEmpty(OrderMessageParser.ParsedMessage parsed) {
        return parsed.items().isEmpty()
                && blank(parsed.recipientName())
                && blank(parsed.recipientPhone())
                && blank(parsed.deliveryAddress())
                && blank(parsed.deliveryArea())
                && blank(parsed.note())
                && parsed.requestedAt() == null
                && parsed.startTime() == null
                && parsed.endTime() == null
                && parsed.stairFloor() == null
                && parsed.itemQuestions().isEmpty()
                && !parsed.invalidPhone()
                && !parsed.invalidTime()
                && !parsed.replaceItems();
    }

    private static boolean validParserOutput(OrderMessageParser.ParsedMessage parsed) {
        return parsed != null
                && parsed.items() != null
                && parsed.items().size() <= OrderMessageParser.MAX_ITEMS
                && parsed.itemQuestions() != null
                && parsed.topics() != null
                && parsed.askedProductIds() != null
                && (parsed.stairFloor() == null || (parsed.stairFloor() >= 0 && parsed.stairFloor() <= 30))
                && parsed.items().stream()
                        .allMatch(
                                item ->
                                        item != null
                                                && !blank(item.productText())
                                                && bounded(item.productText(), 100)
                                                && item.action() != null
                                                && (item.action() == OrderMessageParser.ItemAction.REMOVE
                                                        ? item.quantity() == 0 : item.quantity() > 0)
                                                && item.quantity() <= 1000)
                && bounded(parsed.recipientName(), 150)
                && bounded(parsed.recipientPhone(), 20)
                && bounded(parsed.deliveryAddress(), 1000)
                && bounded(parsed.deliveryArea(), 150)
                && bounded(parsed.note(), 500)
                && DeliveryWindow.isValid(parsed.requestedAt(), parsed.requestedUntil());
    }

    private record Conversation(
            MessageChannel channel,
            Long customerId,
            String externalId,
            String verifiedPhone,
            Long userId) {
        static Conversation website(Customer customer) {
            return new Conversation(
                    MessageChannel.WEBSITE, customer.getId(), null, null, customer.getUserId());
        }

        static Conversation zalo(CustomerChannel channel) {
            return new Conversation(
                    MessageChannel.ZALO,
                    channel.getCustomerId(),
                    channel.getExternalUserId(),
                    channel.getVerifiedPhone(),
                    null);
        }
    }
}
