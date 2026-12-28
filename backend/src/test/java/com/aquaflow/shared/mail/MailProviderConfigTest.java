package com.aquaflow.shared.mail;

import com.aquaflow.auth.application.RegistrationMail;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

class MailProviderConfigTest {
    private final ApplicationContextRunner app = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
            .withBean(Clock.class, Clock::systemUTC)
            .withUserConfiguration(MailProviderConfig.class, RegistrationMail.class);
    private final ApplicationContextRunner gmail = app.withPropertyValues("app.mail.provider=gmail-api",
            "app.mail.gmail.client-id=id", "app.mail.gmail.client-secret=secret", "app.mail.gmail.refresh-token=token");

    @Test
    void smtpStaysTheDefault() {
        for (String provider : new String[] {"smtp", ""})
            app.withPropertyValues("spring.mail.host=smtp.example.com", "app.mail.provider=" + provider)
                    .run(context -> assertThat(context).hasSingleBean(JavaMailSender.class)
                            .doesNotHaveBean(GmailApiMailSender.class));
    }

    @Test
    void gmailApiReplacesSmtpEvenWhenSmtpHostIsSet() {
        gmail.withPropertyValues("spring.mail.host=smtp.gmail.com")
                .run(context -> assertThat(context).getBean(JavaMailSender.class)
                        .isInstanceOf(GmailApiMailSender.class));
    }

    @Test
    void registrationCodesNeedSmtpHostOnlyForSmtp() {
        String[] registration = {"app.registration.verify-email=true", "app.registration.from=store@example.com"};
        gmail.withPropertyValues(registration).run(context -> assertThat(context).hasNotFailed());
        app.withPropertyValues(registration).run(context -> assertThat(context).getFailure()
                .rootCause().hasMessageContaining("REGISTRATION_VERIFY_EMAIL=true needs SMTP_HOST"));
    }

    @Test
    void incompleteOrUnknownConfigurationStopsStartup() {
        gmail.withPropertyValues("app.mail.gmail.refresh-token=").run(context -> assertThat(context).getFailure()
                .rootCause().hasMessageContaining("GMAIL_REFRESH_TOKEN"));
        app.withPropertyValues("app.mail.provider=gmail").run(context -> assertThat(context).getFailure()
                .rootCause().hasMessageContaining("MAIL_PROVIDER must be"));
    }
}
