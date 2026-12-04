package com.aquaflow.messageorder.application;

import java.util.Optional;

public interface ZaloPhoneVerification {
    Optional<String> begin(String phone);

    boolean verify(String challengeId, String code);
}
