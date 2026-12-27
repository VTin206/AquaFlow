package com.aquaflow.messageorder.application;

import jakarta.annotation.PreDestroy;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component("boundedOrderParser")
public class BoundedOrderParser implements OrderMessageParser {
    private final OrderMessageParser provider;
    private final long timeoutMillis;
    private final ThreadPoolExecutor workers =
            new ThreadPoolExecutor(
                    4,
                    4,
                    30,
                    TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(8),
                    Thread.ofPlatform().daemon().name("message-order-parser-", 0).factory());

    public BoundedOrderParser(
            @Qualifier("messageOrderParserProvider") OrderMessageParser provider,
            @Value("${app.message-order.parser-timeout-ms:2000}") long timeoutMillis) {
        this.provider = provider;
        this.timeoutMillis = timeoutMillis;
        workers.allowCoreThreadTimeOut(true);
    }

    @Override
    public ParsedMessage parse(String message) {
        return parse(message, ParseContext.EMPTY);
    }

    @Override
    public ParsedMessage parse(String message, ParseContext context) {
        FutureTask<ParsedMessage> task = new FutureTask<>(() -> provider.parse(message, context));
        workers.execute(task);
        try {
            return task.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException e) {
            throw new IllegalStateException("Message parser failed or exceeded its time limit", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Message parsing was interrupted", e);
        } finally {
            if (task.cancel(true)) workers.remove(task);
        }
    }

    @PreDestroy
    void close() {
        workers.shutdownNow();
    }
}
