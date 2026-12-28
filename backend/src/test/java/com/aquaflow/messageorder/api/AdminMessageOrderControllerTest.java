package com.aquaflow.messageorder.api;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aquaflow.auth.application.JwtService;
import com.aquaflow.messageorder.application.MessageOrderService;
import com.aquaflow.messageorder.application.MessageOrderService.ManualOrderItem;
import com.aquaflow.messageorder.application.MessageOrderService.ManualOrderPreview;
import com.aquaflow.shared.config.SecurityConfig;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Phân tích tin nhắn khách dành cho người nhận đơn: chủ cửa hàng và nhân viên bán hàng. */
@WebMvcTest(
        value = AdminMessageOrderController.class,
        properties = "app.jwt.secret=test-test-test-test-test-test-test-test")
@Import(SecurityConfig.class)
class AdminMessageOrderControllerTest {

    private static final String PREVIEW_URL = "/api/v1/admin/message-orders/preview";
    private static final String CONTENT = "2 thùng Aquafina";

    @Autowired private MockMvc mockMvc;
    @MockBean private MessageOrderService service;
    @MockBean private JwtService jwtService;
    @MockBean private UserDetailsService userDetailsService;

    private static MockHttpServletRequestBuilder preview() {
        return post(PREVIEW_URL)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"" + CONTENT + "\"}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "SALES_STAFF"})
    void orderTakersCanPreviewPastedMessage(String role) throws Exception {
        when(service.previewManualOrder(CONTENT))
                .thenReturn(Optional.of(new ManualOrderPreview(
                        null, List.of(new ManualOrderItem("Aquafina", 2, 1L, "Aquafina 500ml", null)))));

        mockMvc.perform(preview().with(user("staff").roles(role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productId").value(1))
                .andExpect(jsonPath("$.items[0].quantity").value(2));
        verify(service).previewManualOrder(CONTENT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DELIVERY_STAFF", "CUSTOMER"})
    void otherRolesCannotPreviewPastedMessage(String role) throws Exception {
        mockMvc.perform(preview().with(user("other").roles(role))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void anonymousRequestReturns401() throws Exception {
        mockMvc.perform(preview()).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser(roles = "SALES_STAFF")
    void otherAdminEndpointsStayClosedToSalesStaff() throws Exception {
        mockMvc.perform(get("/api/v1/admin/shop-articles")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/message-orders/other")).andExpect(status().isForbidden());
    }
}
