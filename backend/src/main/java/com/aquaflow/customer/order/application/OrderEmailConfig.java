package com.aquaflow.customer.order.application;

import com.aquaflow.customer.order.repository.OrderQueryRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@ConditionalOnProperty(name = "app.order-email.enabled", havingValue = "true")
class OrderEmailConfig {
    @Bean
    ThreadPoolTaskExecutor orderEmailExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("order-email-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(50);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }

    @Bean
    OrderEmail orderEmail(OrderQueryRepository orders, JavaMailSender sender,
            @Value("${app.order-email.from}") String from) {
        if (from.isBlank()) throw new IllegalArgumentException("ORDER_EMAIL_ENABLED=true needs SMTP_FROM");
        return new OrderEmail(orders, sender, from, orderEmailExecutor());
    }
}
