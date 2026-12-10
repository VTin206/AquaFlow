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
                        OffsetDateTime.parse("2026-12-05T10:00:00+07:00"),
                        OffsetDateTime.parse("2026-12-05T12:00:00+07:00"),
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
