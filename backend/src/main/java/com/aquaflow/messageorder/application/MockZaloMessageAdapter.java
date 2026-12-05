package com.aquaflow.messageorder.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "app.message-order.zalo.mode",
        havingValue = "mock",
        matchIfMissing = true)
public class MockZaloMessageAdapter implements ZaloMessageAdapter {
    private static final Logger log = LoggerFactory.getLogger(MockZaloMessageAdapter.class);

    public void sendText(String externalUserId, String text) {
        log.debug("Zalo mock captured an outbound reply ({} chars)", text.length());
    }
}
