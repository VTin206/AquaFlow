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
        when(parser.parse(anyString(), any()))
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
        assertThat(outbound.getAllValues().get(1).getContent())
                .contains("Chưa tìm thấy “Unknown Water” (số lượng 2)");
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
        when(parser.parse(anyString(), any()))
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
        when(parser.parse(anyString(), any())).thenThrow(new RuntimeException("timeout"));
        service.sendWebsite(7L, "please order water");
        ArgumentCaptor<ChatMessage> outbound = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(outbound.capture());
        assertThat(outbound.getAllValues().get(1).getContent()).contains("chưa xử lý được");
    }

    @Test
    void asksForTimeWhenCustomerOnlyProvidesADeliveryDate() {
        when(parser.parse(anyString(), any()))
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
        OrderDraft draft = editableDraft();
        var updatedAt = draft.getUpdatedAt();
        when(parser.parse(anyString(), any())).thenReturn(new OrderMessageParser.ParsedMessage(
                List.of(new OrderMessageParser.RequestedItem("Aquafina", -2)),
                null, null, null, null, null, null, null));

        service.sendWebsite(7L, "Aquafina");

        verify(drafts, never()).save(any());
        verifyNoInteractions(orders);
        assertThat(draft.getUpdatedAt()).isEqualTo(updatedAt);
        assertThat(draft.getItems()).singleElement().extracting(OrderDraftItem::getQuantity).isEqualTo(1);
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
        var saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().getLast().getContent()).contains("chưa xử lý được");
    }

    @Test
    void offTopicMessageWithoutDraftGetsGuidanceAndCreatesNoDraft() {
        when(parser.parse(anyString(), any())).thenReturn(new OrderMessageParser.ParsedMessage(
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
        when(parser.parse(anyString(), any())).thenReturn(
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
        when(parser.parse(anyString(), any())).thenReturn(parsedItems(List.of(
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
        when(parser.parse(anyString(), any())).thenReturn(parsedItems(List.of(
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
        when(parser.parse(anyString(), any())).thenReturn(new OrderMessageParser.ParsedMessage(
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
        when(parser.parse(anyString(), any())).thenReturn(new OrderMessageParser.ParsedMessage(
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
        when(parser.parse(anyString(), any())).thenReturn(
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
        when(parser.parse(anyString(), any())).thenReturn(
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
        when(parser.parse(anyString(), any())).thenReturn(new OrderMessageParser.ParsedMessage(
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
        when(parser.parse(anyString(), any())).thenReturn(new OrderMessageParser.ParsedMessage(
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
        when(parser.parse(anyString(), any())).thenReturn(parsedItems(List.of(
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

    @Test
    void sendsCatalogDraftAndOpenQuestionsToParserWithoutPersonalData() {
        OrderDraft draft = editableDraft();
        draft.setProductQuestions(AQUAFINA_QUESTION);
        when(products.findByActive(true)).thenReturn(catalog());
        lastShopMessage("Bạn muốn loại nào?", OffsetDateTime.now());
        when(parser.parse(anyString(), any())).thenReturn(parsedItems(List.of()));

        service.sendWebsite(7L, "loại 500ml nha");

        var context = sentContext();
        assertThat(context.catalog())
                .contains(new OrderMessageParser.CatalogProduct(101L, "Aquafina 500ml", "chai"))
                .hasSize(4);
        assertThat(context.draftItems()).containsExactly(new OrderMessageParser.DraftLine(101L, 1));
        assertThat(context.openQuestions()).containsExactly(AQUAFINA_QUESTION);
        assertThat(context.lastShopMessage()).isEqualTo("Bạn muốn loại nào?");
        assertThat(context.toString()).doesNotContain("Lan", "0901234567", "12 Le Loi", "An Khánh");
    }

    @Test
    void doesNotSendDraftSummaryOrOldShopMessageToParser() {
        editableDraft();
        when(parser.parse(anyString(), any())).thenReturn(parsedItems(List.of()));

        lastShopMessage("Nháp #4: 1 × Aquafina 500ml. Giao cho Lan tại 12 Le Loi", OffsetDateTime.now());
        service.sendWebsite(7L, "ok");
        assertThat(sentContext().lastShopMessage()).isNull();

        clearInvocations(parser);
        lastShopMessage("Bạn muốn loại nào?", OffsetDateTime.now().minusHours(25));
        service.sendWebsite(7L, "ok");
        assertThat(sentContext().lastShopMessage()).isNull();
    }

    @Test
    void choosingAnOfferedProductClosesTheQuestionAndKeepsOtherItems() {
        OrderDraft draft = draftWith(103L, AQUAFINA_QUESTION);
        reply(item("Aquafina 1.5L", 2, 102L));

        service.sendWebsite(7L, "2 thùng Aquafina 1.5L");

        assertThat(quantities(draft)).containsExactlyInAnyOrderEntriesOf(Map.of(103L, 1, 102L, 2));
        assertThat(draft.getProductQuestions()).isNull();
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
    }

    @Test
    void shortReplyUsesTheProductThatTheParserPickedFromTheQuestion() {
        OrderDraft draft = draftWith(103L, AQUAFINA_QUESTION);
        reply(item("cái cuối", 2, 102L));

        service.sendWebsite(7L, "lấy cái cuối đi");

        assertThat(quantities(draft)).containsEntry(102L, 2);
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
    }

    @Test
    void answeringOneOfTwoQuestionsKeepsTheOther() {
        String lavie = "Có nhiều sản phẩm phù hợp với “lavie” (số lượng 3): LaVie 19L; LaVie 500ml.";
        OrderDraft draft = draftWith(null, AQUAFINA_QUESTION + "\n" + lavie);
        reply(item("Aquafina 500ml", 2, 101L));

        service.sendWebsite(7L, "aquafina loại 500ml");

        assertThat(quantities(draft)).containsExactlyEntriesOf(Map.of(101L, 2));
        assertThat(draft.getProductQuestions()).isEqualTo(lavie);
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.NEEDS_INFO);
    }

    @Test
    void addingAnotherProductDoesNotDropThePendingQuestion() {
        OrderDraft draft = draftWith(null, AQUAFINA_QUESTION);
        reply(new OrderMessageParser.RequestedItem(
                "LaVie 500ml", 1, OrderMessageParser.ItemAction.ADD, List.of(104L)));

        service.sendWebsite(7L, "thêm 1 LaVie 500ml");

        assertThat(quantities(draft)).containsExactlyEntriesOf(Map.of(104L, 1));
        assertThat(draft.getProductQuestions()).isEqualTo(AQUAFINA_QUESTION);
    }

    @Test
    void unavailableProductNoticeDoesNotBlockTheOrderAfterCustomerPicksAnother() {
        OrderDraft draft = draftWith(103L, "Chưa tìm thấy “coca” trong danh mục.");
        reply(item("Aquafina 500ml", 2, 101L));

        service.sendWebsite(7L, "vậy lấy 2 Aquafina 500ml");

        assertThat(draft.getProductQuestions()).isNull();
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
    }

    @Test
    void droppingAProductStillInQuestionClosesTheQuestion() {
        OrderDraft draft = draftWith(103L, AQUAFINA_QUESTION + "\nChưa tìm thấy “coca” trong danh mục.");
        reply(new OrderMessageParser.RequestedItem("aquafina", 0, OrderMessageParser.ItemAction.REMOVE),
                new OrderMessageParser.RequestedItem("coca", 0, OrderMessageParser.ItemAction.REMOVE));

        service.sendWebsite(7L, "thôi bỏ aquafina với coca đi");

        assertThat(quantities(draft)).containsExactlyEntriesOf(Map.of(103L, 1));
        assertThat(draft.getProductQuestions()).isNull();
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
    }

    @Test
    void removingByBrandOnlyTargetsTheProductInTheDraft() {
        OrderDraft draft = draftWith(103L, null);
        draft.addItem(new OrderDraftItem(101L, 2));
        reply(new OrderMessageParser.RequestedItem("aquafina", 0, OrderMessageParser.ItemAction.REMOVE));

        service.sendWebsite(7L, "bỏ aquafina");

        assertThat(quantities(draft)).containsExactlyEntriesOf(Map.of(103L, 1));
        assertThat(draft.getProductQuestions()).isNull();
    }

    @Test
    void narrowerQuestionReplacesTheOldOneAndRemembersQuantity() {
        OrderDraft draft = draftWith(103L, "Có nhiều sản phẩm phù hợp với “nước” (số lượng 2): "
                + "Aquafina 500ml; Aquafina 1.5L; LaVie 500ml.");
        reply(item("aquafina", 2, 101L, 102L));

        service.sendWebsite(7L, "aquafina á");

        assertThat(draft.getProductQuestions().lines()).singleElement().asString()
                .contains("“aquafina” (số lượng 2)", "Aquafina 500ml", "Aquafina 1.5L")
                .doesNotContain("LaVie");
    }

    @Test
    void parserCannotPickOneProductForAVagueNameTheShopNeverOffered() {
        OrderDraft draft = draftWith(103L, null);
        reply(item("aquafina", 2, 101L));

        service.sendWebsite(7L, "2 aquafina");

        assertThat(quantities(draft)).containsExactlyEntriesOf(Map.of(103L, 1));
        assertThat(draft.getProductQuestions()).contains("Aquafina 500ml", "Aquafina 1.5L");
    }

    @Test
    void genericNameAsksWithTheProductsThatTheParserFound() {
        OrderDraft draft = draftWith(103L, null);
        reply(item("nước suối", 2, 101L, 104L));

        service.sendWebsite(7L, "2 thùng nước suối");

        assertThat(draft.getProductQuestions()).contains("Aquafina 500ml", "LaVie 500ml").doesNotContain("Chưa tìm thấy");
    }

    @Test
    void stairFloorQuestionOnlyClosesWithAValidFloor() {
        OrderDraft draft = draftWith(103L, OrderMessageParser.STAIR_FLOOR_QUESTION);
        reply(item("Aquafina 500ml", 1, 101L));
        service.sendWebsite(7L, "1 Aquafina 500ml");
        assertThat(draft.getProductQuestions()).isEqualTo(OrderMessageParser.STAIR_FLOOR_QUESTION);

        when(parser.parse(anyString(), any())).thenReturn(new OrderMessageParser.ParsedMessage(
                List.of(), null, null, null, null, null, null, null, null, null,
                false, 3, false, false, List.of()));
        service.sendWebsite(7L, "tầng 3 thôi");
        assertThat(draft.getProductQuestions()).isNull();
        assertThat(draft.getStairFloor()).isEqualTo(3);
        assertThat(draft.getStatus()).isEqualTo(OrderDraft.Status.READY);
    }

    @Test
    void parserOnlyFieldsStayOutOfTheAdminPreviewJson() throws Exception {
        String json = new com.fasterxml.jackson.databind.ObjectMapper()
                .findAndRegisterModules()
                .writeValueAsString(asking(List.of(item("Aquafina 500ml", 2, 101L)),
                        List.of(OrderMessageParser.Topic.PRODUCTS), List.of(101L)));
        assertThat(json).contains("productText", "quantity", "action", "itemQuestions")
                .doesNotContain("productIds", "topics", "askedProductIds");
    }

    @Test
    void askingForBrandsListsThemWithoutNaggingAboutTheDraft() {
        OrderDraft draft = draftWith(103L, null);
        draft.updateDetails(null, null, null, null, null, null, null, false);
        when(parser.parse(anyString(), any())).thenReturn(
                asking(List.of(), List.of(OrderMessageParser.Topic.BRANDS), List.of()));

        assertThat(replyTo("bạn có thương hiệu nào")).contains("Aquafina, LaVie").doesNotContain("bổ sung");
        assertThat(quantities(draft)).containsExactlyEntriesOf(Map.of(103L, 1));
        verify(drafts, never()).save(any());
    }

    @Test
    void askingWhatIsSoldWithoutADraftShowsOneProductPerBrandAndCreatesNoDraft() {
        when(products.findByActive(true)).thenReturn(catalog());
        when(parser.parse(anyString(), any())).thenReturn(asking(List.of(),
                List.of(OrderMessageParser.Topic.BRANDS, OrderMessageParser.Topic.PRODUCTS), List.of()));

        assertThat(replyTo("bạn có loại nước gì, hãng nào"))
                .contains("4 sản phẩm của Aquafina, LaVie", "Aquafina 500ml – 10.000 ₫/chai", "LaVie 19L – 20.000 ₫/chai")
                .doesNotContain("LaVie 500ml", "thương hiệu:", "bổ sung");
        verify(drafts, never()).save(any());
    }

    @Test
    void askingForAPriceAnswersFromTheCatalog() {
        draftWith(103L, null);
        when(parser.parse(anyString(), any())).thenReturn(
                asking(List.of(), List.of(OrderMessageParser.Topic.PRODUCTS), List.of(101L)));

        assertThat(replyTo("aquafina 500ml giá bao nhiêu"))
                .contains("Aquafina 500ml – 10.000 ₫/chai").doesNotContain("LaVie", "bổ sung");
    }

    @Test
    void otherQuestionsGetGuidanceInsteadOfDraftReminders() {
        OrderDraft draft = draftWith(103L, AQUAFINA_QUESTION);
        when(parser.parse(anyString(), any())).thenReturn(
                asking(List.of(), List.of(OrderMessageParser.Topic.OTHER), List.of()));

        assertThat(replyTo("phí ship bao nhiêu")).contains("chỉ hỗ trợ đặt nước").doesNotContain("bổ sung", "phí");
        assertThat(draft.getProductQuestions()).isEqualTo(AQUAFINA_QUESTION);
    }

    @Test
    void orderingAndAskingInOneMessageDoesBoth() {
        OrderDraft draft = draftWith(103L, null);
        when(parser.parse(anyString(), any())).thenReturn(asking(List.of(item("Aquafina 500ml", 2, 101L)),
                List.of(OrderMessageParser.Topic.PRODUCTS), List.of(104L)));

        assertThat(replyTo("lấy 2 aquafina 500ml, lavie 500ml giá sao"))
                .contains("LaVie 500ml – 20.000 ₫/chai", "đã sẵn sàng");
        assertThat(quantities(draft)).containsEntry(101L, 2);
    }

    private static OrderMessageParser.ParsedMessage asking(List<OrderMessageParser.RequestedItem> items,
            List<OrderMessageParser.Topic> topics, List<Long> askedIds) {
        return new OrderMessageParser.ParsedMessage(items, null, null, null, null, null, null, null, null, null,
                false, null, false, false, List.of(), topics, askedIds);
    }

    private String replyTo(String text) {
        service.sendWebsite(7L, text);
        var saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(saved.capture());
        return saved.getAllValues().getLast().getContent();
    }

    private static final String AQUAFINA_QUESTION =
            "Có nhiều sản phẩm phù hợp với “aquafina” (số lượng 2): Aquafina 500ml; Aquafina 1.5L.";

    private List<Product> catalog() {
        return List.of(aquafina, product(102L, "Aquafina 1.5L"), product(103L, "LaVie 19L"),
                product(104L, "LaVie 500ml"));
    }

    private static Product product(Long id, String name) {
        Product product = new Product("SKU" + id, name, name.split(" ")[0], "chai", null, null, new BigDecimal("20000"));
        ReflectionTestUtils.setField(product, "id", id);
        return product;
    }

    /** Nháp đủ thông tin giao hàng, có 1 sản phẩm (hoặc chưa có gì) và các câu hỏi đang chờ. */
    private OrderDraft draftWith(Long productId, String questions) {
        OrderDraft draft = editableDraft();
        draft.replaceItems(productId == null ? List.of() : List.of(new OrderDraftItem(productId, 1)));
        draft.setProductQuestions(questions);
        when(products.findByActive(true)).thenReturn(catalog());
        return draft;
    }

    private void reply(OrderMessageParser.RequestedItem... items) {
        when(parser.parse(anyString(), any())).thenReturn(parsedItems(List.of(items)));
    }

    private static OrderMessageParser.RequestedItem item(String text, int quantity, Long... ids) {
        return new OrderMessageParser.RequestedItem(text, quantity, OrderMessageParser.ItemAction.SET, List.of(ids));
    }

    private static Map<Long, Integer> quantities(OrderDraft draft) {
        Map<Long, Integer> result = new HashMap<>();
        draft.getItems().forEach(item -> result.put(item.getProductId(), item.getQuantity()));
        return result;
    }

    private void lastShopMessage(String content, OffsetDateTime at) {
        var message = new ChatMessage(MessageChannel.WEBSITE, 11L, null, ChatMessage.Direction.OUTBOUND, content, null);
        ReflectionTestUtils.setField(message, "createdAt", at);
        when(messages.findFirstByChannelAndCustomerIdAndDirectionOrderByIdDesc(
                MessageChannel.WEBSITE, 11L, ChatMessage.Direction.OUTBOUND)).thenReturn(Optional.of(message));
    }

    private OrderMessageParser.ParseContext sentContext() {
        var context = ArgumentCaptor.forClass(OrderMessageParser.ParseContext.class);
        verify(parser).parse(anyString(), context.capture());
        return context.getValue();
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
