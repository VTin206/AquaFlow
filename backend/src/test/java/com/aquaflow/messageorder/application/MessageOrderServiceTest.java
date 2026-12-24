package com.aquaflow.messageorder.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aquaflow.customer.domain.Customer;
import com.aquaflow.customer.order.api.dto.OrderResponse;
import com.aquaflow.customer.order.application.OrderService;
import com.aquaflow.customer.repository.CustomerRepository;
import com.aquaflow.inventory.domain.Product;
import com.aquaflow.inventory.repository.ProductRepository;
import com.aquaflow.messageorder.api.MessageOrderDtos.*;
import com.aquaflow.messageorder.domain.*;
import com.aquaflow.messageorder.repository.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@ExtendWith(MockitoExtension.class)
class MessageOrderServiceTest {
    @Mock ChatMessageRepository messages;
    @Mock OrderDraftRepository drafts;
    @Mock CustomerChannelRepository channels;
    @Mock CustomerRepository customers;
    @Mock ProductRepository products;
    @Mock OrderMessageParser parser;
    @Mock OrderService orders;
    @Mock ZaloMessageAdapter zalo;
    @Mock ZaloPhoneVerification verification;
    MessageOrderService service;
    Customer customer;
    Product aquafina;

    @BeforeEach
    void setup() {
        service =
                new MessageOrderService(
                        messages,
                        drafts,
                        channels,
                        customers,
                        products,
                        parser,
                        orders,
                        zalo,
                        verification);
        lenient().when(orders.deliveryFeeFor(any(), anyInt())).thenReturn(new BigDecimal("15000"));
        customer = new Customer(7L, "Test Customer", "0901234567");
        ReflectionTestUtils.setField(customer, "id", 11L);
        aquafina =
                new Product(
                        "SKU1",
                        "Aquafina 500ml",
                        "Aquafina",
                        "chai",
                        null,
                        null,
                        new BigDecimal("10000"));
        ReflectionTestUtils.setField(aquafina, "id", 101L);
        lenient().when(customers.findByUserIdAndActiveTrue(7L)).thenReturn(Optional.of(customer));
        lenient().when(customers.lockActiveById(11L)).thenReturn(Optional.of(customer));
        lenient().when(messages.save(any())).thenAnswer(i -> i.getArgument(0));
        lenient()
                .when(messages.findTop100ByChannelAndCustomerIdOrderByIdDesc(any(), any()))
                .thenReturn(List.of());
    }

    @Test
    void asksWhenProductIsNotInCatalog() {
        when(parser.parse(anyString()))
                .thenReturn(
                        new OrderMessageParser.ParsedMessage(
                                List.of(new OrderMessageParser.RequestedItem("Unknown Water", 2)),
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null));
        when(drafts.findTop20ByChannelAndCustomerIdOrderByCreatedAtDesc(any(), any()))
                .thenReturn(List.of());
        when(drafts.save(any()))
                .thenAnswer(
                        i -> {
                            OrderDraft d = i.getArgument(0);
                            if (d.getId() == null) ReflectionTestUtils.setField(d, "id", 1L);
                            return d;
                        });
        when(products.findByActive(true)).thenReturn(List.of(aquafina));
        service.sendWebsite(7L, "2 Unknown Water");
        ArgumentCaptor<ChatMessage> outbound = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(outbound.capture());
        assertThat(outbound.getAllValues().get(1).getContent()).contains("Chưa tìm thấy");
    }

    @Test
    void asksCustomerToChooseWhenSeveralProductsMatch() {
        Product second =
                new Product(
                        "SKU2",
                        "Aquafina 1.5L",
                        "Aquafina",
                        "chai",
                        null,
                        null,
                        new BigDecimal("20000"));
        ReflectionTestUtils.setField(second, "id", 102L);
        when(parser.parse(anyString()))
                .thenReturn(
                        new OrderMessageParser.ParsedMessage(
                                List.of(new OrderMessageParser.RequestedItem("Aquafina", 1)),
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null));
        when(drafts.findTop20ByChannelAndCustomerIdOrderByCreatedAtDesc(any(), any()))
                .thenReturn(List.of());
        when(drafts.save(any()))
                .thenAnswer(
                        i -> {
                            OrderDraft d = i.getArgument(0);
                            if (d.getId() == null) ReflectionTestUtils.setField(d, "id", 1L);
                            return d;
                        });
        when(products.findByActive(true)).thenReturn(List.of(aquafina, second));
        service.sendWebsite(7L, "1 Aquafina");
        ArgumentCaptor<ChatMessage> outbound = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(outbound.capture());
        assertThat(outbound.getAllValues().get(1).getContent()).contains("Có nhiều sản phẩm");
    }

    @Test
    void returnsSafeFallbackWhenParserTimesOut() {
        when(parser.parse(anyString())).thenThrow(new RuntimeException("timeout"));
        service.sendWebsite(7L, "please order water");
        ArgumentCaptor<ChatMessage> outbound = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(outbound.capture());
        assertThat(outbound.getAllValues().get(1).getContent()).contains("chưa xử lý được");
    }

    @Test
    void asksForTimeWhenCustomerOnlyProvidesADeliveryDate() {
        when(parser.parse(anyString()))
                .thenReturn(
                        new OrderMessageParser.ParsedMessage(
                                List.of(),
                                null,
                                null,
                                null,
                                null,
                                OffsetDateTime.of(
                                        LocalDate.of(2026, 12, 5),
                                        LocalTime.MIDNIGHT,
                                        ZoneOffset.ofHours(7)),
                                null,
                                null));
        when(drafts.findTop20ByChannelAndCustomerIdOrderByCreatedAtDesc(any(), any()))
                .thenReturn(List.of());
        when(drafts.save(any()))
                .thenAnswer(
                        i -> {
                            OrderDraft d = i.getArgument(0);
                            if (d.getId() == null) ReflectionTestUtils.setField(d, "id", 1L);
                            return d;
                        });
        service.sendWebsite(7L, "giao ngày 2026-12-05");
        ArgumentCaptor<ChatMessage> outbound = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(outbound.capture());
        assertThat(outbound.getAllValues().get(1).getContent()).contains("khung giờ giao");
    }

    @Test
    void rejectsInvalidParserDataWithoutChangingADraft() {
        when(parser.parse(anyString())).thenReturn(new OrderMessageParser.ParsedMessage(
                List.of(new OrderMessageParser.RequestedItem("Aquafina", -2)),
                null, null, null, null, null, null, null));

        service.sendWebsite(7L, "Aquafina");

        verifyNoInteractions(drafts, orders);
        var saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().getLast().getContent()).contains("chưa xử lý được");
    }

    @Test
    void offTopicMessageWithoutDraftGetsGuidanceAndCreatesNoDraft() {
        when(parser.parse(anyString())).thenReturn(new OrderMessageParser.ParsedMessage(
                List.of(), null, null, null, null, null, null, null));
        when(drafts.findTop20ByChannelAndCustomerIdOrderByCreatedAtDesc(any(), any()))
                .thenReturn(List.of());

        service.sendWebsite(7L, "shop ơi mấy giờ đóng cửa vậy");

        verify(drafts, never()).save(any());
        var saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().getLast().getContent()).contains("chỉ hỗ trợ đặt nước");
    }

    @Test
    void ignoresDuplicateZaloWebhookMessage() {
        when(messages.insertZaloIfNew("zalo-user", "hello", "msg-1")).thenReturn(0);
        assertThat(service.receiveZalo("zalo-user", "hello", "msg-1")).isEmpty();
        verifyNoInteractions(parser, zalo);
    }

    @Test
    void customerCannotAccessAnotherCustomersDraft() {
        OrderDraft draft = readyDraft(1L);
        when(drafts.lockById(4L)).thenReturn(Optional.of(draft));
        assertThatThrownBy(() -> service.confirmWebsiteDraft(4L, 7L, null))
                .hasMessageContaining("Draft not found");
        verifyNoInteractions(orders);
    }

    @Test
    void customerCanEditProductsAndDeliveryDetailsBeforeConfirmation() {
        OrderDraft draft = readyDraft(11L);
        when(drafts.lockById(4L)).thenReturn(Optional.of(draft));
        when(products.findById(101L)).thenReturn(Optional.of(aquafina));
        var update =
                new UpdateDraftRequest(
                        "Mai",
                        "0902222222",
                        "99 Le Loi",
                        "Phường An Khánh",
                        OffsetDateTime.now(MessageOrderService.SHOP_OFFSET).plusDays(1).withHour(10),
                        OffsetDateTime.now(MessageOrderService.SHOP_OFFSET).plusDays(1).withHour(12),
                        null,
                        List.of(new DraftItemUpdate(101L, 3)));
        var result = service.updateWebsiteDraft(4L, 7L, update);
        assertThat(result.status()).isEqualTo("READY");
        assertThat(result.items()).singleElement().extracting(DraftItem::quantity).isEqualTo(3);
        assertThat(result.recipientName()).isEqualTo("Mai");
    }

    @Test
    void confirmationIsIdempotentAndCreatesOneMessageOrder() {
        OrderDraft draft = readyDraft(11L);
        when(drafts.lockById(4L)).thenReturn(Optional.of(draft));
        when(products.findById(101L)).thenReturn(Optional.of(aquafina));
        OrderResponse order =
                new OrderResponse(
                        99L,
                        "AF-001",
                        11L,
                        null,
                        com.aquaflow.customer.order.domain.OrderChannel.MESSAGE,
                        com.aquaflow.customer.order.domain.FulfillmentType.DELIVERY,
                        com.aquaflow.customer.order.domain.OrderStatus.PENDING,
                        com.aquaflow.customer.order.domain.PaymentStatus.UNPAID,
                        "Lan",
                        "0901234567",
                        "12 Le Loi",
                        "Phường An Khánh",
                        OffsetDateTime.now().plusDays(1),
                        new BigDecimal("10000"),
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        new BigDecimal("10000"),
                        OffsetDateTime.now(),
                        null,
                        null,
                        null,
                        List.of());
        when(orders.createForConfirmedMessageDraft(any(), eq(11L), eq(7L))).thenReturn(order);
        when(orders.findById(99L)).thenReturn(Optional.of(order));
        var first = service.confirmWebsiteDraft(4L, 7L, null);
        var second = service.confirmWebsiteDraft(4L, 7L, null);
        assertThat(first.order().id()).isEqualTo(99L);
        assertThat(second.order().id()).isEqualTo(99L);
        verify(orders, times(1)).createForConfirmedMessageDraft(any(), eq(11L), eq(7L));
    }

    @Test
    void addsSameProductAcrossTurnsAndWithinOneMessage() {
        OrderDraft draft = editableDraft();
        when(products.findByActive(true)).thenReturn(List.of(aquafina));
        when(parser.parse(anyString())).thenReturn(
                parsedItems(List.of(new OrderMessageParser.RequestedItem("Aquafina", 3, OrderMessageParser.ItemAction.ADD))),
                parsedItems(List.of(
                        new OrderMessageParser.RequestedItem("Aquafina", 2),
                        new OrderMessageParser.RequestedItem("Aquafina", 3, OrderMessageParser.ItemAction.ADD))));
        service.sendWebsite(7L, "Thêm 3 Aquafina");
        assertThat(draft.getItems()).singleElement().extracting(OrderDraftItem::getQuantity).isEqualTo(4);
        service.sendWebsite(7L, "2 Aquafina và thêm 3 Aquafina nữa");
        assertThat(draft.getItems()).singleElement().extracting(OrderDraftItem::getQuantity).isEqualTo(5);
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
    }

    @Test
    void removesProductWithoutKeepingItInTheDraft() {
        OrderDraft draft = editableDraft();
        Product lavie = new Product("SKU2", "LaVie 19L", "LaVie", "Bình", null, null, new BigDecimal("50000"));
        ReflectionTestUtils.setField(lavie, "id", 102L);
        draft.addItem(new OrderDraftItem(102L, 1));
        when(products.findByActive(true)).thenReturn(List.of(aquafina, lavie));
        when(parser.parse(anyString())).thenReturn(parsedItems(List.of(
                new OrderMessageParser.RequestedItem("Aquafina", 0, OrderMessageParser.ItemAction.REMOVE))));
        service.sendWebsite(7L, "Bỏ Aquafina giúp mình");
        assertThat(draft.getItems()).singleElement().extracting(OrderDraftItem::getProductId).isEqualTo(102L);
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
    }

    @Test
    void explicitOnlyKeepReplacesAllItems() {
        OrderDraft draft = editableDraft();
        Product lavie = new Product("SKU2", "LaVie 19L", "LaVie", "Bình", null, null, new BigDecimal("50000"));
        ReflectionTestUtils.setField(lavie, "id", 102L);
        when(products.findByActive(true)).thenReturn(List.of(aquafina, lavie));
        when(parser.parse(anyString())).thenReturn(parsedItems(List.of(
                new OrderMessageParser.RequestedItem("Aquafina", 0, OrderMessageParser.ItemAction.REMOVE),
                new OrderMessageParser.RequestedItem("LaVie", 2))));
        service.sendWebsite(7L, "Bỏ Aquafina, chỉ giữ 2 LaVie");
        assertThat(draft.getItems()).singleElement().extracting(OrderDraftItem::getProductId).isEqualTo(102L);
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
        assertThat(draft.getProductQuestions()).isNull();
    }

    @Test
    void invalidPhoneCorrectionClearsPreviousNumberAndStopsConfirmation() {
        OrderDraft draft = editableDraft();
        when(parser.parse(anyString())).thenReturn(new OrderMessageParser.ParsedMessage(
                List.of(), null, null, null, null, null, null, null, null, null,
                false, null, true, false, List.of()));
        service.sendWebsite(7L, "Đổi số điện thoại thành 12345");
        assertThat(draft.getRecipientPhone()).isNull();
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.NEEDS_INFO);
    }

    @Test
    void invalidTimeWindowCannotBecomeSingleTimeAppointment() {
        OrderDraft draft = editableDraft();
        var day = OffsetDateTime.now(MessageOrderService.SHOP_OFFSET).plusDays(1);
        when(parser.parse(anyString())).thenReturn(new OrderMessageParser.ParsedMessage(
                List.of(), null, null, null, null, day, null, null, LocalTime.of(16, 0),
                LocalTime.of(14, 0), false, null, false, true, List.of()));
        service.sendWebsite(7L, "Giao 16h đến 14h");
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.NEEDS_INFO);
        assertThat(draft.getRequestedDeliveryAt().toLocalTime()).isEqualTo(LocalTime.MIDNIGHT);
        assertThat(draft.getRequestedDeliveryUntil()).isNull();
    }

    @Test
    void pastReadyDraftCannotProduceAnOrder() {
        OrderDraft draft = readyDraft(11L);
        var yesterday = OffsetDateTime.now(MessageOrderService.SHOP_OFFSET).minusDays(1);
        draft.updateDetails("Lan", "0901234567", "12 Le Loi", "Phường An Khánh",
                yesterday, yesterday.plusHours(1), null, false);
        when(drafts.lockById(4L)).thenReturn(Optional.of(draft));
        assertThatThrownBy(() -> service.confirmWebsiteDraft(4L, 7L, null))
                .isInstanceOf(com.aquaflow.shared.api.ConflictException.class);
        verify(orders, never()).createForConfirmedMessageDraft(any(), any(), any());
    }

    @Test
    void remembersTimeBeforeDateAndUsesItWhenDateArrives() {
        OrderDraft draft = editableDraft();
        draft.updateDetails("Lan", "0901234567", "12 Le Loi", "Phường An Khánh",
                null, null, null, false);
        var day = LocalDate.now(MessageOrderService.SHOP_OFFSET).plusDays(1);
        when(parser.parse(anyString())).thenReturn(
                new OrderMessageParser.ParsedMessage(List.of(), null, null, null, null, null,
                        null, null, LocalTime.of(9, 0), LocalTime.of(11, 0)),
                new OrderMessageParser.ParsedMessage(List.of(), null, null, null, null,
                        day.atStartOfDay().atOffset(MessageOrderService.SHOP_OFFSET), null, null));
        service.sendWebsite(7L, "Giao từ 9h tới 11h");
        assertThat(draft.getPendingStartTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(draft.getRequestedDeliveryAt()).isNull();
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.NEEDS_INFO);
        service.sendWebsite(7L, "Giao ngày mai nhé");
        assertThat(draft.getRequestedDeliveryAt()).isEqualTo(day.atTime(9, 0).atOffset(MessageOrderService.SHOP_OFFSET));
        assertThat(draft.getRequestedDeliveryUntil()).isEqualTo(day.atTime(11, 0).atOffset(MessageOrderService.SHOP_OFFSET));
        assertThat(draft.getPendingStartTime()).isNull();
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
    }

    @Test
    void parserWarningPreventsReadyStatusAndSurvivesUnrelatedMessage() {
        OrderDraft draft = editableDraft();
        when(parser.parse(anyString())).thenReturn(
                new OrderMessageParser.ParsedMessage(List.of(), null, null, null, null, null, null,
                        null, null, null, false, null, false, false, List.of("Tối đa 20 sản phẩm.")),
                new OrderMessageParser.ParsedMessage(List.of(), "Mai", null, null, null, null, null, null));
        service.sendWebsite(7L, "Đặt 21 sản phẩm");
        service.sendWebsite(7L, "Người nhận là Mai");
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.NEEDS_INFO);
        assertThat(draft.getProductQuestions()).contains("20");
        assertThat(draft.getItems()).hasSize(1);
    }

    @Test
    void stairsExplicitlyMentionedInChatUpdateTheDraftFloor() {
        OrderDraft draft = editableDraft();
        when(parser.parse(anyString())).thenReturn(new OrderMessageParser.ParsedMessage(
                List.of(), null, null, null, null, null, null, "mang lên tầng 3 bằng thang bộ"));
        service.sendWebsite(7L, "Mang lên tầng 3 bằng thang bộ");
        assertThat(draft.getStairFloor()).isEqualTo(3);
    }

    @Test
    void suggestsBothBidricoVariantsAndRecognizesSupportedWardWithCitySuffix() {
        Product bottle = new Product("BIDRICO-19L", "Nước tinh khiết Bidrico 19L úp", "Bidrico",
                "Bình", null, null, new BigDecimal("45000"));
        ReflectionTestUtils.setField(bottle, "id", 102L);
        Product carton = new Product("IW-26", "Nước tinh khiết Bidrico 500ml", "Bidrico",
                "Thùng", 24, null, new BigDecimal("78000"));
        ReflectionTestUtils.setField(carton, "id", 103L);
        when(products.findByActive(true)).thenReturn(List.of(bottle, carton, aquafina));
        when(parser.parse(anyString())).thenReturn(new OrderMessageParser.ParsedMessage(
                List.of(new OrderMessageParser.RequestedItem("birdrico", 1)), null, null,
                "Bến Thành HCM", null, null, null, null));
        when(drafts.findTop20ByChannelAndCustomerIdOrderByCreatedAtDesc(any(), any())).thenReturn(List.of());
        when(drafts.save(any())).thenAnswer(invocation -> {
            OrderDraft draft = invocation.getArgument(0);
            ReflectionTestUtils.setField(draft, "id", 4L);
            return draft;
        });
        service.sendWebsite(7L, "1 birdrico, bến thành hcm");
        var capture = ArgumentCaptor.forClass(OrderDraft.class);
        verify(drafts, times(2)).save(capture.capture());
        OrderDraft draft = capture.getValue();
        assertThat(draft.getDeliveryArea()).isEqualTo("Phường Bến Thành");
        assertThat(draft.getDeliveryAddress()).isNull();
        assertThat(draft.getItems()).isEmpty();
        assertThat(draft.getProductQuestions()).contains("Bidrico 19L", "45.000", "Bidrico 500ml", "78.000");
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.NEEDS_INFO);
    }

    @Test
    void exactReplyClearsPreviousProductQuestionOnAnEmptyDraft() {
        OrderDraft draft = editableDraft();
        draft.replaceItems(List.of());
        draft.setProductQuestions("Có phải bạn muốn Bidrico 19L?");
        when(products.findByActive(true)).thenReturn(List.of(aquafina));
        when(parser.parse(anyString())).thenReturn(parsedItems(List.of(
                new OrderMessageParser.RequestedItem("Aquafina 500ml", 1))));
        service.sendWebsite(7L, "1 Aquafina 500ml");
        assertThat(draft.getItems()).hasSize(1);
        assertThat(draft.getProductQuestions()).isNull();
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
    }

    @Test
    void productConsultationListsAvailableProductsWithoutCreatingDraft() {
        when(products.findByActive(true)).thenReturn(List.of(aquafina));
        service.sendWebsite(7L, "tư vấn sản phẩm");
        var saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().getLast().getContent()).contains("Aquafina 500ml", "10.000");
        verifyNoInteractions(drafts, parser);
    }

    private OrderDraft editableDraft() {
        OrderDraft draft = readyDraft(11L);
        when(drafts.findTop20ByChannelAndCustomerIdOrderByCreatedAtDesc(any(), any())).thenReturn(List.of(draft));
        when(drafts.lockById(4L)).thenReturn(Optional.of(draft));
        return draft;
    }

    private OrderMessageParser.ParsedMessage parsedItems(List<OrderMessageParser.RequestedItem> items) {
        return new OrderMessageParser.ParsedMessage(items, null, null, null, null, null, null, null);
    }

    private OrderDraft readyDraft(Long customerId) {
        OrderDraft draft =
                new OrderDraft(
                        MessageChannel.WEBSITE,
                        customerId,
                        null,
                        OffsetDateTime.now().plusHours(20));
        ReflectionTestUtils.setField(draft, "id", 4L);
        draft.addItem(new OrderDraftItem(101L, 1));
        draft.updateDetails(
                "Lan",
                "0901234567",
                "12 Le Loi",
                "Phường An Khánh",
                OffsetDateTime.now().plusDays(1).withHour(10),
                OffsetDateTime.now().plusDays(1).withHour(12),
                null,
                true);
        draft.setStatus(OrderDraft.Status.READY);
        return draft;
    }
}
