package com.aquaflow.messageorder.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

class BoundedOrderParserTest {
    @Test
    void passesTheConversationContextToTheProvider() {
        AtomicReference<OrderMessageParser.ParseContext> received = new AtomicReference<>();
        BoundedOrderParser parser = new BoundedOrderParser(new MockOrderParserProvider() {
            @Override
            public ParsedMessage parse(String message, ParseContext context) {
                received.set(context);
                return super.parse(message, context);
            }
        }, 2000);
        var context = new OrderMessageParser.ParseContext(List.of(), List.of(), List.of("Loại nào?"), null);
        try {
            assertThat(parser.parse("đặt 2 Aquafina", context).items()).hasSize(1);
            assertThat(received.get()).isSameAs(context);
        } finally {
            parser.close();
        }
    }

    @Test
    void timesOutWaitingForAnUnresponsiveProvider() {
        CountDownLatch providerBlocked = new CountDownLatch(1);
        BoundedOrderParser parser =
                new BoundedOrderParser(
                        text -> {
                            try {
                                providerBlocked.await();
                                return null;
                            } catch (InterruptedException exception) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException(exception);
                            }
                        },
                        50);
        try {
            assertThatThrownBy(() -> parser.parse("2 Aquafina"))
                    .hasCauseInstanceOf(TimeoutException.class);
        } finally {
            providerBlocked.countDown();
            parser.close();
        }
    }
}
