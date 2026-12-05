package com.aquaflow.auth.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** ID token (JWT) mà nút "Đăng nhập bằng Google" trả về trong trường {@code credential}. */
public record GoogleLoginRequest(@NotBlank @Size(max = 4096) String credential) {
}
