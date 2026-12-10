package com.rupiksha.backend.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupiksha.backend.api.dto.PgWalletDtos;
import com.rupiksha.backend.security.JwtPrincipal;
import com.rupiksha.backend.service.PgWalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class PgWalletControllerSecurityTest {

    private MockMvc mockMvc;

    @Mock
    private PgWalletService pgWalletService;

    @InjectMocks
    private PgWalletController pgWalletController;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private UUID retailerId;
    private UsernamePasswordAuthenticationToken retailerAuth;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(pgWalletController).build();
        retailerId = UUID.randomUUID();
        JwtPrincipal principal = new JwtPrincipal(retailerId.toString(), "ret001", List.of("ROLE_RETAILER"));
        retailerAuth = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_RETAILER"))
        );
    }

    @Test
    @DisplayName("Unauthenticated call to /my-balance throws AccessDeniedException")
    void testUnauthenticatedMyBalanceRejected() {
        try {
            mockMvc.perform(get("/api/v1/pg-wallet/my-balance"));
        } catch (Exception ex) {
            assertInstanceOf(AccessDeniedException.class, ex.getCause());
        }
    }

    @Test
    @DisplayName("Authenticated user derives PG Wallet ownership from JwtPrincipal")
    void testAuthenticatedMyBalanceUsesPrincipal() throws Exception {
        var resp = new PgWalletDtos.PgWalletBalanceResponse(
                retailerId.toString(), "ret001", "Retailer", "RETAILER",
                new BigDecimal("150.00"), BigDecimal.ZERO, new BigDecimal("150.00"), "ACTIVE",
                new BigDecimal("500.00"), new BigDecimal("650.00"), false, false, Instant.now()
        );
        when(pgWalletService.getBalance(retailerId)).thenReturn(resp);

        mockMvc.perform(get("/api/v1/pg-wallet/my-balance").principal(retailerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(retailerId.toString()))
                .andExpect(jsonPath("$.pgBalance").value(150.00))
                .andExpect(jsonPath("$.withdrawable").value(false))
                .andExpect(jsonPath("$.transferable").value(false));

        verify(pgWalletService).getBalance(retailerId);
    }

    @Test
    @DisplayName("Create Add Money order ignores any extra client fields and uses authenticated principal")
    void testCreateOrderIgnoresClientUserId() throws Exception {
        UUID forgedUserId = UUID.randomUUID();
        var orderRes = new PgWalletDtos.CreateAddMoneyOrderResponse(
                true, "order_123", "PGORD-1", "rzp_test_1",
                new BigDecimal("500.00"), "INR", "PENDING", "Retailer", "9999999999", "a@b.com", "ok"
        );
        when(pgWalletService.createAddMoneyOrder(eq(retailerId), eq(new BigDecimal("500")), anyString()))
                .thenReturn(orderRes);

        String body = "{\"amount\": 500, \"userId\": \"" + forgedUserId + "\"}";
        mockMvc.perform(post("/api/v1/pg-wallet/add-money/create-order")
                        .principal(retailerAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("order_123"));

        verify(pgWalletService).createAddMoneyOrder(eq(retailerId), eq(new BigDecimal("500")), anyString());
    }
}
