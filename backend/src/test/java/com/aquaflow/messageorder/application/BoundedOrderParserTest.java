package com.aquaflow.messageorder.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeoutException;

class BoundedOrderParserTest {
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
