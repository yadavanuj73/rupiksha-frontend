package com.rupiksha.backend.api;

import com.rupiksha.aeps.repository.PayoutTransactionRepository;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.repository.*;
import com.rupiksha.backend.security.JwtPrincipal;
import com.rupiksha.backend.security.JwtService;
import com.rupiksha.backend.service.HierarchyService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminPgWalletVisibilityTest {

    @Mock private PayoutTransactionRepository payoutTransactionRepository;
    @Mock private UserRepository userRepository;
    @Mock private WalletRepository walletRepository;
    @Mock private PgWalletRepository pgWalletRepository;
    @Mock private BbpsTransactionRepository bbpsTransactionRepository;
    @Mock private CommissionTransactionRepository commissionTransactionRepository;
    @Mock private TxnRepository txnRepository;
    @Mock private HierarchyService hierarchyService;
    @Mock private RoleRepository roleRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtService jwtService;
    @Mock private UserServiceRepository userServiceRepository;

    private User makeUser(UUID id, String username, RoleName roleName) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setFullName(username + " Name");
        u.setMobile("9999999999");
        u.setStatus(UserStatus.APPROVED);
        u.setKycStatus(KycStatus.APPROVED);
        Role r = new Role();
        r.setName(roleName);
        u.setRoles(Set.of(r));
        return u;
    }

    @Test
    @DisplayName("Dashboard live returns separate Main Wallet Float and PG Wallet aggregate for Admin")
    void dashboardLiveReturnsSeparateAggregatesForAdmin() {
        DashboardController controller = new DashboardController(
                payoutTransactionRepository, userRepository, walletRepository,
                pgWalletRepository, bbpsTransactionRepository, commissionTransactionRepository,
                txnRepository, hierarchyService);

        JwtPrincipal adminPrincipal = new JwtPrincipal(UUID.randomUUID().toString(), "admin", List.of("ADMIN"));
        when(hierarchyService.isAdmin(adminPrincipal)).thenReturn(true);

        Wallet w1 = new Wallet();
        w1.setBalance(new BigDecimal("100.50"));
        when(walletRepository.findAll()).thenReturn(List.of(w1));
        when(pgWalletRepository.sumAllBalances()).thenReturn(new BigDecimal("250.75"));
        when(userRepository.findAll()).thenReturn(Collections.emptyList());
        when(bbpsTransactionRepository.findAll(any(Pageable.class))).thenReturn(Page.empty());

        ResponseEntity<Map<String, Object>> res = controller.getLiveDashboard(adminPrincipal);

        assertThat(res.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().get("wallet")).isEqualTo(100.50);
        assertThat(res.getBody().get("pgWallet")).isEqualTo(250.75);
        verify(pgWalletRepository, times(1)).sumAllBalances();
        verify(pgWalletRepository, never()).sumBalancesForUsers(any());
    }

    @Test
    @DisplayName("Dashboard live scopes PG Wallet aggregate for non-Admin and handles null safely")
    void dashboardLiveScopesPgWalletForNonAdmin() {
        DashboardController controller = new DashboardController(
                payoutTransactionRepository, userRepository, walletRepository,
                pgWalletRepository, bbpsTransactionRepository, commissionTransactionRepository,
                txnRepository, hierarchyService);

        UUID distId = UUID.randomUUID();
        UUID downlineId = UUID.randomUUID();
        Set<UUID> scope = Set.of(distId, downlineId);
        JwtPrincipal distPrincipal = new JwtPrincipal(distId.toString(), "dist1", List.of("DISTRIBUTOR"));
        when(hierarchyService.isAdmin(distPrincipal)).thenReturn(false);
        when(hierarchyService.getDownlineUserIds(distId)).thenReturn(scope);
        when(walletRepository.findByUserIdIn(any())).thenReturn(Collections.emptyList());
        when(pgWalletRepository.sumBalancesForUsers(scope)).thenReturn(null);
        when(userRepository.findAllById(scope)).thenReturn(Collections.emptyList());
        when(bbpsTransactionRepository.findAll(any(Pageable.class))).thenReturn(Page.empty());

        ResponseEntity<Map<String, Object>> res = controller.getLiveDashboard(distPrincipal);

        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().get("pgWallet")).isEqualTo(0.0);
        verify(pgWalletRepository, times(1)).sumBalancesForUsers(scope);
        verify(pgWalletRepository, never()).sumAllBalances();
    }

    @Test
    @DisplayName("AdminController listUsers batch-loads pgWalletBalance by userId and keeps wallets separate")
    void listUsersBatchLoadsPgWalletByUserId() {
        AdminController adminController = new AdminController(
                userRepository, roleRepository, passwordEncoder, jwtService,
                walletRepository, pgWalletRepository, userServiceRepository,
                hierarchyService, null, null);

        JwtPrincipal adminPrincipal = new JwtPrincipal(UUID.randomUUID().toString(), "admin", List.of("ADMIN"));
        when(hierarchyService.isAdmin(adminPrincipal)).thenReturn(true);

        UUID u1Id = UUID.randomUUID();
        UUID u2Id = UUID.randomUUID();
        UUID u3Id = UUID.randomUUID();
        User u1 = makeUser(u1Id, "ret1", RoleName.RETAILER);
        User u2 = makeUser(u2Id, "dist1", RoleName.DISTRIBUTOR);
        User u3 = makeUser(u3Id, "sd1", RoleName.SUPER_DISTRIBUTOR);

        when(userRepository.findAll()).thenReturn(List.of(u1, u2, u3));

        Wallet w1 = new Wallet(); w1.setUser(u1); w1.setBalance(new BigDecimal("120.00"));
        Wallet w2 = new Wallet(); w2.setUser(u2); w2.setBalance(new BigDecimal("340.00"));
        when(walletRepository.findByUserIdIn(any())).thenReturn(List.of(w1, w2));

        PgWallet pw1 = new PgWallet(); pw1.setUser(u1); pw1.setBalance(new BigDecimal("55.25"));
        PgWallet pw3 = new PgWallet(); pw3.setUser(u3); pw3.setBalance(new BigDecimal("999.99"));
        when(pgWalletRepository.findByUserIdIn(any())).thenReturn(List.of(pw1, pw3));

        Map<String, Object> result = adminController.listUsers(adminPrincipal);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> users = (List<Map<String, Object>>) result.get("users");

        assertThat(users).hasSize(3);
        Map<String, Map<String, Object>> byId = new HashMap<>();
        users.forEach(dto -> byId.put((String) dto.get("id"), dto));

        assertThat(byId.get(u1Id.toString()).get("walletBalance")).isEqualTo(new BigDecimal("120.00"));
        assertThat(byId.get(u1Id.toString()).get("pgWalletBalance")).isEqualTo(new BigDecimal("55.25"));

        assertThat(byId.get(u2Id.toString()).get("walletBalance")).isEqualTo(new BigDecimal("340.00"));
        assertThat(byId.get(u2Id.toString()).get("pgWalletBalance")).isEqualTo(BigDecimal.ZERO);

        assertThat(byId.get(u3Id.toString()).get("walletBalance")).isEqualTo(BigDecimal.ZERO);
        assertThat(byId.get(u3Id.toString()).get("pgWalletBalance")).isEqualTo(new BigDecimal("999.99"));

        // Verify single batch query (no N+1)
        verify(pgWalletRepository, times(1)).findByUserIdIn(any());
        verify(pgWalletRepository, never()).findByUserId(any());
    }

    @Test
    @DisplayName("Controllers enforce authentication and Admin/hierarchy authorization")
    void controllersEnforceAuthorization() {
        PreAuthorize dashboardAuth = DashboardController.class.getAnnotation(PreAuthorize.class);
        PreAuthorize adminAuth = AdminController.class.getAnnotation(PreAuthorize.class);
        PreAuthorize memberAuth = AdminMemberController.class.getAnnotation(PreAuthorize.class);

        assertThat(dashboardAuth).isNotNull();
        assertThat(dashboardAuth.value()).isEqualTo("isAuthenticated()");
        assertThat(adminAuth).isNotNull();
        assertThat(adminAuth.value()).contains("ADMIN");
        assertThat(memberAuth).isNotNull();
        assertThat(memberAuth.value()).contains("ADMIN");
    }
}
