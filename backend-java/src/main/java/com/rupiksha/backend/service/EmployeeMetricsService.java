package com.rupiksha.backend.service;

import com.rupiksha.aeps.entity.AepsTransactionEngine;
import com.rupiksha.aeps.entity.PayoutTransaction;
import com.rupiksha.aeps.repository.AepsTransactionEngineRepository;
import com.rupiksha.aeps.repository.PayoutTransactionRepository;
import com.rupiksha.backend.api.dto.EmployeeDtos;
import com.rupiksha.backend.domain.*;
import com.rupiksha.backend.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class EmployeeMetricsService {

    public static final String CAT_AEPS = "AEPS";
    public static final String CAT_RECHARGE = "RECHARGE";
    public static final String CAT_BBPS = "BBPS";
    public static final String CAT_PAYOUT = "PAYOUT";
    public static final String CAT_WALLET = "WALLET";
    public static final String CAT_CMS = "CMS";
    public static final String CAT_DMT = "DMT";
    public static final String CAT_OTHER = "OTHER";

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;

    private final AepsTransactionEngineRepository aepsRepository;
    private final PayoutTransactionRepository payoutRepository;
    private final RechargeRepository rechargeRepository;
    private final BbpsTransactionRepository bbpsRepository;
    private final WalletTransferRepository walletTransferRepository;
    private final TxnRepository txnRepository;
    private final FingpayCmsTransactionRepository cmsRepository;
    private final FingpayUpiCashTransactionRepository upiCashRepository;
    private final CommissionTransactionRepository commissionRepository;

    public EmployeeMetricsService(
            AepsTransactionEngineRepository aepsRepository,
            PayoutTransactionRepository payoutRepository,
            RechargeRepository rechargeRepository,
            BbpsTransactionRepository bbpsRepository,
            WalletTransferRepository walletTransferRepository,
            TxnRepository txnRepository
    ) {
        this(aepsRepository, payoutRepository, rechargeRepository, bbpsRepository,
                walletTransferRepository, txnRepository, null, null, null);
    }

    @Autowired
    public EmployeeMetricsService(
            AepsTransactionEngineRepository aepsRepository,
            PayoutTransactionRepository payoutRepository,
            RechargeRepository rechargeRepository,
            BbpsTransactionRepository bbpsRepository,
            WalletTransferRepository walletTransferRepository,
            TxnRepository txnRepository,
            FingpayCmsTransactionRepository cmsRepository,
            FingpayUpiCashTransactionRepository upiCashRepository,
            CommissionTransactionRepository commissionRepository
    ) {
        this.aepsRepository = aepsRepository;
        this.payoutRepository = payoutRepository;
        this.rechargeRepository = rechargeRepository;
        this.bbpsRepository = bbpsRepository;
        this.walletTransferRepository = walletTransferRepository;
        this.txnRepository = txnRepository;
        this.cmsRepository = cmsRepository;
        this.upiCashRepository = upiCashRepository;
        this.commissionRepository = commissionRepository;
    }

    public record MetricsResult(
            long totalTransactions,
            long successTransactions,
            long failedTransactions,
            long pendingTransactions,
            BigDecimal totalVolume,
            List<EmployeeDtos.ServiceBreakdownItem> serviceBreakdown,
            List<EmployeeDtos.DateTrendPoint> dailyTrend,
            List<EmployeeDtos.ScopedTransactionItem> transactions
    ) {}

    public record DashboardOverviewResult(
            MetricsResult metrics,
            List<EmployeeDtos.ServiceCardStats> serviceCards,
            BigDecimal todayCharges,
            BigDecimal todayCommission
    ) {}

    private record CollectedData(
            List<EmployeeDtos.ScopedTransactionItem> items,
            Map<String, BigDecimal> payoutChargesByOrderId
    ) {}

    @Transactional(readOnly = true)
    public MetricsResult computeMetrics(
            Map<UUID, User> scopedUsers,
            Set<String> allowedCategories,
            Instant startInstant,
            Instant endInstant,
            String categoryFilter,
            String statusFilter,
            String searchFilter
    ) {
        if (scopedUsers == null || scopedUsers.isEmpty()) {
            return emptyResult();
        }
        CollectedData collected = collectScopedTransactions(
                scopedUsers, allowedCategories, startInstant, endInstant, categoryFilter, statusFilter, searchFilter
        );
        return aggregateItems(collected.items(), scopedUsers.values(), startInstant, endInstant);
    }

    @Transactional(readOnly = true)
    public DashboardOverviewResult computeDashboardOverview(
            Map<UUID, User> scopedUsers,
            Set<String> allowedCategories,
            Instant filterStart,
            Instant filterEnd,
            boolean canViewTxnMetrics,
            boolean showAmounts
    ) {
        LocalDate todayIst = LocalDate.now(IST);
        Instant todayStart = todayIst.atStartOfDay(IST).toInstant();
        Instant todayEnd = todayIst.plusDays(1).atStartOfDay(IST).toInstant().minusNanos(1);
        Instant monthStart = todayIst.withDayOfMonth(1).atStartOfDay(IST).toInstant();

        Map<String, Boolean> cardAllowed = resolveCardPermissions(allowedCategories, canViewTxnMetrics);

        if (!canViewTxnMetrics || scopedUsers == null || scopedUsers.isEmpty()) {
            List<EmployeeDtos.ServiceCardStats> emptyCards = buildServiceCards(
                    List.of(), List.of(), Map.of(), Map.of(), Map.of(),
                    todayStart, todayEnd, monthStart, cardAllowed, showAmounts
            );
            return new DashboardOverviewResult(emptyResult(), emptyCards, BigDecimal.ZERO, BigDecimal.ZERO);
        }

        CollectedData filteredData = collectScopedTransactions(
                scopedUsers, allowedCategories, filterStart, filterEnd, "ALL", null, null
        );
        MetricsResult metrics = aggregateItems(filteredData.items(), scopedUsers.values(), filterStart, filterEnd);

        boolean coversLiveMonth = (filterStart == null || !filterStart.isAfter(monthStart))
                && (filterEnd == null || !filterEnd.isBefore(todayEnd));
        CollectedData liveMonthData = coversLiveMonth
                ? filteredData
                : collectScopedTransactions(scopedUsers, allowedCategories, monthStart, todayEnd, "ALL", null, null);

        Map<String, BigDecimal> todayCommMap = showAmounts
                ? fetchCommissionMap(scopedUsers.keySet(), todayStart, todayEnd)
                : Map.of();
        Map<String, BigDecimal> monthCommMap = showAmounts
                ? fetchCommissionMap(scopedUsers.keySet(), monthStart, todayEnd)
                : Map.of();

        List<EmployeeDtos.ServiceCardStats> cards = buildServiceCards(
                filteredData.items(),
                liveMonthData.items(),
                liveMonthData.payoutChargesByOrderId(),
                todayCommMap,
                monthCommMap,
                todayStart,
                todayEnd,
                monthStart,
                cardAllowed,
                showAmounts
        );

        BigDecimal todayCharges = BigDecimal.ZERO;
        BigDecimal todayCommission = BigDecimal.ZERO;
        if (showAmounts) {
            for (EmployeeDtos.ServiceCardStats card : cards) {
                if (!card.allowed()) continue;
                if (card.chargesBased()) {
                    todayCharges = todayCharges.add(card.todayCommOrCharge());
                } else {
                    todayCommission = todayCommission.add(card.todayCommOrCharge());
                }
            }
        }

        return new DashboardOverviewResult(metrics, cards, todayCharges, todayCommission);
    }

    private CollectedData collectScopedTransactions(
            Map<UUID, User> scopedUsers,
            Set<String> allowedCategories,
            Instant startInstant,
            Instant endInstant,
            String categoryFilter,
            String statusFilter,
            String searchFilter
    ) {
        boolean allowAll = allowedCategories == null;
        String reqCat = categoryFilter == null || categoryFilter.isBlank()
                ? "ALL" : categoryFilter.trim().toUpperCase(Locale.ROOT);
        String reqStatus = statusFilter == null || statusFilter.isBlank()
                ? null : statusFilter.trim().toUpperCase(Locale.ROOT);
        String cleanSearch = searchFilter == null || searchFilter.isBlank()
                ? null : searchFilter.trim().toLowerCase(Locale.ROOT);

        List<EmployeeDtos.ScopedTransactionItem> collected = new ArrayList<>();
        Map<String, BigDecimal> payoutCharges = new HashMap<>();
        Set<UUID> linkedTxnIds = new HashSet<>();
        Set<UUID> userIds = scopedUsers.keySet();
        boolean hasDateRange = startInstant != null || endInstant != null;
        Instant effStart = startInstant != null ? startInstant : Instant.EPOCH;
        Instant effEnd = endInstant != null ? endInstant : Instant.parse("2100-01-01T00:00:00Z");
        LocalDateTime effStartLdt = LocalDateTime.ofInstant(effStart, ZoneId.systemDefault());
        LocalDateTime effEndLdt = LocalDateTime.ofInstant(effEnd, ZoneId.systemDefault());

        // 1. AEPS
        if (("ALL".equals(reqCat) || CAT_AEPS.equals(reqCat)) && (allowAll || allowedCategories.contains(CAT_AEPS))) {
            List<AepsTransactionEngine> aepsList = hasDateRange
                    ? aepsRepository.findForScopedUsersBetween(userIds, effStartLdt, effEndLdt)
                    : aepsRepository.findForScopedUsers(userIds);
            for (AepsTransactionEngine t : aepsList) {
                if (t.getUserId() == null || !scopedUsers.containsKey(t.getUserId())) continue;
                Instant created = toInstant(t.getInitiatedAt());
                if (!withinDateRange(created, startInstant, endInstant)) continue;
                User u = scopedUsers.get(t.getUserId());
                collected.add(buildItem(
                        t.getTransactionId(),
                        t.getReferenceNumber(),
                        t.getServiceType() != null ? t.getServiceType() : "AEPS",
                        CAT_AEPS,
                        t.getAmount(),
                        normalizeStatus(t.getStatus()),
                        u,
                        t.getProvider(),
                        t.getProviderMessage(),
                        created
                ));
            }
        }

        // 2. PAYOUT
        if (("ALL".equals(reqCat) || CAT_PAYOUT.equals(reqCat)) && (allowAll || allowedCategories.contains(CAT_PAYOUT))) {
            List<String> userIdStrings = userIds.stream().map(UUID::toString).toList();
            List<PayoutTransaction> payoutList = hasDateRange
                    ? payoutRepository.findForScopedUsersBetween(userIdStrings, effStartLdt, effEndLdt)
                    : payoutRepository.findForScopedUsers(userIdStrings);
            for (PayoutTransaction p : payoutList) {
                UUID uId = tryParseUuid(p.getUserId());
                if (uId == null || !scopedUsers.containsKey(uId)) continue;
                Instant created = toInstant(p.getCreatedAt());
                if (!withinDateRange(created, startInstant, endInstant)) continue;
                String normStatus = normalizeStatus(p.getStatus());
                if (!"FAILED".equals(normStatus) && !"REFUNDED".equalsIgnoreCase(p.getRefundStatus())) {
                    BigDecimal charge = p.getTotalChargedAmount() != null
                            ? p.getTotalChargedAmount()
                            : (p.getChargeAmount() != null ? p.getChargeAmount() : BigDecimal.ZERO);
                    payoutCharges.put(p.getOrderId(), charge);
                }
                User u = scopedUsers.get(uId);
                collected.add(buildItem(
                        p.getOrderId(),
                        p.getUtr() != null ? p.getUtr() : p.getOrderId(),
                        "PAYOUT (" + (p.getTransferMode() != null ? p.getTransferMode() : "IMPS") + ")",
                        CAT_PAYOUT,
                        p.getAmount(),
                        normStatus,
                        u,
                        maskTail(p.getAccountNumber()),
                        p.getResponseMessage() != null ? p.getResponseMessage() : p.getBeneficiaryName(),
                        created
                ));
            }
        }

        // 3. RECHARGE
        if (("ALL".equals(reqCat) || CAT_RECHARGE.equals(reqCat)) && (allowAll || allowedCategories.contains(CAT_RECHARGE))) {
            List<Recharge> rechargeList = hasDateRange
                    ? rechargeRepository.findForScopedUsersBetween(userIds, effStart, effEnd)
                    : rechargeRepository.findForScopedUsers(userIds);
            for (Recharge r : rechargeList) {
                User u = r.getUser();
                if (u == null || !scopedUsers.containsKey(u.getId())) continue;
                Instant created = r.getCreatedAt();
                if (!withinDateRange(created, startInstant, endInstant)) continue;
                collected.add(buildItem(
                        r.getMerchantRefNo(),
                        r.getOperatorTxnId() != null ? r.getOperatorTxnId() : r.getMerchantRefNo(),
                        "DH".equalsIgnoreCase(r.getServiceType()) ? "DTH RECHARGE" : "MOBILE RECHARGE",
                        CAT_RECHARGE,
                        r.getAmount(),
                        normalizeStatus(r.getStatus() != null ? r.getStatus().name() : null),
                        scopedUsers.get(u.getId()),
                        r.getMobileNo(),
                        r.getDescription() != null ? r.getDescription() : r.getOperatorCode(),
                        created
                ));
            }
        }

        // 4. BBPS
        boolean fetchBbps = ("ALL".equals(reqCat) || CAT_BBPS.equals(reqCat))
                && (allowAll || allowedCategories.contains(CAT_BBPS));
        if (fetchBbps) {
            List<BbpsTransaction> allBbps = hasDateRange
                    ? bbpsRepository.findForScopedUsersBetween(userIds, effStart, effEnd)
                    : bbpsRepository.findForScopedUsers(userIds);
            for (BbpsTransaction b : allBbps) {
                if (b.getTxn() != null && b.getTxn().getId() != null) {
                    linkedTxnIds.add(b.getTxn().getId());
                }
                User u = b.getUser();
                if (u == null || !scopedUsers.containsKey(u.getId())) continue;
                Instant created = b.getCreatedAt();
                if (!withinDateRange(created, startInstant, endInstant)) continue;
                collected.add(buildItem(
                        b.getMerchantRefNo(),
                        b.getProviderTxnId() != null ? b.getProviderTxnId() : b.getRequestId(),
                        b.getCategory() != null ? b.getCategory() : "BBPS",
                        CAT_BBPS,
                        b.getAmount(),
                        normalizeStatus(b.getStatus()),
                        scopedUsers.get(u.getId()),
                        b.getMobileNumber(),
                        b.getBillerName(),
                        created
                ));
            }
            if (hasDateRange) {
                List<UUID> bbpsLinked = bbpsRepository.findLinkedTxnIdsForUsers(userIds);
                if (bbpsLinked != null) linkedTxnIds.addAll(bbpsLinked);
            }
        }

        // 5. WALLET
        if (("ALL".equals(reqCat) || CAT_WALLET.equals(reqCat)) && (allowAll || allowedCategories.contains(CAT_WALLET))) {
            List<WalletTransfer> wtList = hasDateRange
                    ? walletTransferRepository.findForScopedUsersBetween(userIds, effStart, effEnd)
                    : walletTransferRepository.findForScopedUsers(userIds);
            for (WalletTransfer wt : wtList) {
                UUID senderId = wt.getSender() != null ? wt.getSender().getId() : null;
                UUID recipientId = wt.getRecipient() != null ? wt.getRecipient().getId() : null;
                User actingUser = null;
                if (senderId != null && scopedUsers.containsKey(senderId)) {
                    actingUser = scopedUsers.get(senderId);
                } else if (recipientId != null && scopedUsers.containsKey(recipientId)) {
                    actingUser = scopedUsers.get(recipientId);
                }
                if (actingUser == null) continue;
                Instant created = wt.getCreatedAt();
                if (!withinDateRange(created, startInstant, endInstant)) continue;
                String recipientLabel = null;
                if (recipientId != null) {
                    User knownRecipient = scopedUsers.get(recipientId);
                    recipientLabel = knownRecipient != null
                            ? knownRecipient.getUsername()
                            : wt.getRecipient().getUsername();
                }
                collected.add(buildItem(
                        wt.getTransferReference(),
                        wt.getTransferReference(),
                        "WALLET_TRANSFER",
                        CAT_WALLET,
                        wt.getAmount(),
                        normalizeStatus(wt.getStatus()),
                        actingUser,
                        recipientLabel,
                        wt.getRemarks(),
                        created
                ));
            }
        }

        // 6. CMS COLLECTIONS (deduplicate linked core Txn rows)
        boolean fetchCms = cmsRepository != null
                && ("ALL".equals(reqCat) || CAT_CMS.equals(reqCat))
                && (allowAll || allowedCategories.contains(CAT_CMS));
        if (fetchCms) {
            List<FingpayCmsTransaction> cmsList = hasDateRange
                    ? cmsRepository.findForScopedUsersBetween(userIds, effStart, effEnd)
                    : cmsRepository.findForScopedUsers(userIds);
            for (FingpayCmsTransaction c : cmsList) {
                if (c.getTxn() != null && c.getTxn().getId() != null) {
                    linkedTxnIds.add(c.getTxn().getId());
                }
                User u = c.getUser();
                if (u == null || !scopedUsers.containsKey(u.getId())) continue;
                Instant created = c.getCreatedAt();
                if (!withinDateRange(created, startInstant, endInstant)) continue;
                String svc = c.getTypeOfTransaction() != null && !c.getTypeOfTransaction().isBlank()
                        ? "CMS (" + c.getTypeOfTransaction() + ")" : "CMS";
                collected.add(buildItem(
                        c.getMerchantTransactionId(),
                        c.getFpTransactionId() != null ? c.getFpTransactionId() : c.getMerchantTransactionId(),
                        svc,
                        CAT_CMS,
                        c.getAmount(),
                        normalizeStatus(c.getInternalStatus()),
                        scopedUsers.get(u.getId()),
                        c.getBcLoginId(),
                        c.getRemarks() != null ? c.getRemarks() : c.getErrorMessage(),
                        created
                ));
            }
            if (hasDateRange) {
                List<UUID> cmsLinked = cmsRepository.findLinkedTxnIdsForUsers(userIds);
                if (cmsLinked != null) linkedTxnIds.addAll(cmsLinked);
            }
        }

        // 7. UPI CASH (deduplicate linked core Txn rows)
        boolean fetchUpiCash = upiCashRepository != null
                && ("ALL".equals(reqCat) || CAT_OTHER.equals(reqCat))
                && (allowAll || allowedCategories.contains(CAT_OTHER));
        if (fetchUpiCash) {
            List<FingpayUpiCashTransaction> upiList = hasDateRange
                    ? upiCashRepository.findForScopedUsersBetween(userIds, effStart, effEnd)
                    : upiCashRepository.findForScopedUsers(userIds);
            for (FingpayUpiCashTransaction uc : upiList) {
                if (uc.getTxn() != null && uc.getTxn().getId() != null) {
                    linkedTxnIds.add(uc.getTxn().getId());
                }
                User u = uc.getUser();
                if (u == null || !scopedUsers.containsKey(u.getId())) continue;
                Instant created = uc.getCreatedAt();
                if (!withinDateRange(created, startInstant, endInstant)) continue;
                collected.add(buildItem(
                        uc.getPartnerRequestId(),
                        uc.getFpTransactionId() != null ? uc.getFpTransactionId() : uc.getPartnerRequestId(),
                        "UPI_CASH_WITHDRAWAL",
                        CAT_OTHER,
                        uc.getAmount(),
                        normalizeStatus(uc.getInternalStatus()),
                        scopedUsers.get(u.getId()),
                        uc.getPayerVpa() != null ? uc.getPayerVpa() : uc.getBcLoginId(),
                        uc.getRemarks() != null ? uc.getRemarks() : uc.getResponseMessage(),
                        created
                ));
            }
            if (hasDateRange) {
                List<UUID> upiLinked = upiCashRepository.findLinkedTxnIdsForUsers(userIds);
                if (upiLinked != null) linkedTxnIds.addAll(upiLinked);
            }
        }

        // 8. GENERIC TXN TABLE (avoid double counting rows linked from BBPS/CMS/UPI-Cash)
        List<Txn> txnList = hasDateRange
                ? txnRepository.findForScopedUsersBetween(userIds, effStart, effEnd)
                : txnRepository.findForScopedUsers(userIds);
        for (Txn t : txnList) {
            if (t.getId() != null && linkedTxnIds.contains(t.getId())) continue;
            User u = t.getUser();
            if (u == null || !scopedUsers.containsKey(u.getId())) continue;
            Instant created = t.getCreatedAt();
            if (!withinDateRange(created, startInstant, endInstant)) continue;
            String cat = mapTxnCategory(t.getServiceType());
            if (!("ALL".equals(reqCat) || cat.equals(reqCat))) continue;
            if (!(allowAll || allowedCategories.contains(cat))) continue;
            collected.add(buildItem(
                    t.getId().toString(),
                    t.getProviderRef() != null ? t.getProviderRef() : t.getId().toString(),
                    t.getServiceType(),
                    cat,
                    t.getAmount(),
                    normalizeStatus(t.getStatus() != null ? t.getStatus().name() : null),
                    scopedUsers.get(u.getId()),
                    t.getProviderRef(),
                    t.getServiceType(),
                    created
            ));
        }

        List<EmployeeDtos.ScopedTransactionItem> filtered = collected.stream()
                .filter(item -> reqStatus == null || "ALL".equals(reqStatus) || item.status().equalsIgnoreCase(reqStatus))
                .filter(item -> matchesSearch(item, cleanSearch))
                .sorted(Comparator.comparing(EmployeeDtos.ScopedTransactionItem::createdAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        return new CollectedData(filtered, payoutCharges);
    }

    private Map<String, Boolean> resolveCardPermissions(Set<String> allowedCategories, boolean canViewTxnMetrics) {
        Map<String, Boolean> map = new LinkedHashMap<>();
        boolean allowAll = allowedCategories == null;
        map.put("AEPS", canViewTxnMetrics && (allowAll || allowedCategories.contains(CAT_AEPS)));
        map.put("PAYOUT", canViewTxnMetrics && (allowAll || allowedCategories.contains(CAT_PAYOUT)));
        map.put("CMS", canViewTxnMetrics && (allowAll || allowedCategories.contains(CAT_CMS)));
        map.put("DMT", canViewTxnMetrics && (allowAll || allowedCategories.contains(CAT_DMT)));
        map.put("BHARAT_CONNECT", canViewTxnMetrics && (allowAll || allowedCategories.contains(CAT_BBPS)));
        map.put("OTHER", canViewTxnMetrics && (allowAll
                || allowedCategories.contains(CAT_OTHER)
                || allowedCategories.contains(CAT_RECHARGE)
                || allowedCategories.contains(CAT_WALLET)));
        return map;
    }

    private Map<String, BigDecimal> fetchCommissionMap(Set<UUID> userIds, Instant start, Instant end) {
        if (commissionRepository == null || userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        Map<String, BigDecimal> byCard = new HashMap<>();
        List<Object[]> rows = commissionRepository.sumScopedCommissionByServiceBetween(userIds, start, end);
        if (rows == null) return byCard;
        for (Object[] row : rows) {
            if (row == null || row.length < 3) continue;
            String serviceType = row[0] != null ? row[0].toString() : "";
            String bbpsCategory = row[1] != null ? row[1].toString() : "";
            BigDecimal sum = row[2] instanceof BigDecimal bd
                    ? bd
                    : (row[2] instanceof Number n ? BigDecimal.valueOf(n.doubleValue()) : BigDecimal.ZERO);
            String cardKey = mapCommissionToCardKey(serviceType, bbpsCategory);
            byCard.merge(cardKey, sum, BigDecimal::add);
        }
        return byCard;
    }

    private List<EmployeeDtos.ServiceCardStats> buildServiceCards(
            List<EmployeeDtos.ScopedTransactionItem> filteredItems,
            List<EmployeeDtos.ScopedTransactionItem> liveMonthItems,
            Map<String, BigDecimal> payoutChargesByOrderId,
            Map<String, BigDecimal> todayCommMap,
            Map<String, BigDecimal> monthCommMap,
            Instant todayStart,
            Instant todayEnd,
            Instant monthStart,
            Map<String, Boolean> cardAllowed,
            boolean showAmounts
    ) {
        List<String[]> specs = List.of(
                new String[]{"AEPS", "AEPS Banking", "false"},
                new String[]{"PAYOUT", "Payout", "true"},
                new String[]{"CMS", "CMS Collections", "false"},
                new String[]{"DMT", "Money Transfer (DMT)", "false"},
                new String[]{"BHARAT_CONNECT", "Bharat Connect", "false"},
                new String[]{"OTHER", "Other Services", "false"}
        );

        Map<String, long[]> filteredCounts = new HashMap<>();
        Map<String, BigDecimal> filteredAmounts = new HashMap<>();
        for (EmployeeDtos.ScopedTransactionItem item : filteredItems) {
            String key = mapCategoryToServiceCardKey(item.category());
            long[] arr = filteredCounts.computeIfAbsent(key, k -> new long[4]);
            arr[0]++;
            if ("SUCCESS".equals(item.status())) {
                arr[1]++;
                BigDecimal amt = item.amount() != null ? item.amount() : BigDecimal.ZERO;
                filteredAmounts.merge(key, amt, BigDecimal::add);
            } else if ("PENDING".equals(item.status())) {
                arr[2]++;
            } else {
                arr[3]++;
            }
        }

        Map<String, long[]> liveCounts = new HashMap<>();
        Map<String, BigDecimal> todayAmtMap = new HashMap<>();
        Map<String, BigDecimal> monthlyAmtMap = new HashMap<>();
        BigDecimal payoutTodayCharge = BigDecimal.ZERO;
        BigDecimal payoutMonthlyCharge = BigDecimal.ZERO;

        for (EmployeeDtos.ScopedTransactionItem item : liveMonthItems) {
            Instant created = item.createdAt();
            if (created == null || created.isBefore(monthStart) || created.isAfter(todayEnd)) continue;
            String key = mapCategoryToServiceCardKey(item.category());
            long[] arr = liveCounts.computeIfAbsent(key, k -> new long[2]); // [0]=todayTxn, [1]=monthlyTxn
            boolean isToday = !created.isBefore(todayStart) && !created.isAfter(todayEnd);
            arr[1]++;
            if (isToday) arr[0]++;

            if ("SUCCESS".equals(item.status()) && showAmounts) {
                BigDecimal amt = item.amount() != null ? item.amount() : BigDecimal.ZERO;
                monthlyAmtMap.merge(key, amt, BigDecimal::add);
                if (isToday) todayAmtMap.merge(key, amt, BigDecimal::add);
            }

            if ("PAYOUT".equals(key) && showAmounts) {
                BigDecimal charge = payoutChargesByOrderId.getOrDefault(item.id(), BigDecimal.ZERO);
                payoutMonthlyCharge = payoutMonthlyCharge.add(charge);
                if (isToday) payoutTodayCharge = payoutTodayCharge.add(charge);
            }
        }

        List<EmployeeDtos.ServiceCardStats> result = new ArrayList<>(specs.size());
        for (String[] spec : specs) {
            String key = spec[0];
            String label = spec[1];
            boolean chargesBased = Boolean.parseBoolean(spec[2]);
            boolean allowed = Boolean.TRUE.equals(cardAllowed.getOrDefault(key, false));
            if (!allowed) {
                result.add(new EmployeeDtos.ServiceCardStats(
                        key, label, false, false, chargesBased,
                        0, BigDecimal.ZERO, BigDecimal.ZERO,
                        0, BigDecimal.ZERO, BigDecimal.ZERO,
                        0, 0, 0, 0, BigDecimal.ZERO
                ));
                continue;
            }
            long[] lArr = liveCounts.getOrDefault(key, new long[2]);
            long[] fArr = filteredCounts.getOrDefault(key, new long[4]);
            BigDecimal tComm = !showAmounts ? BigDecimal.ZERO
                    : (chargesBased ? payoutTodayCharge : todayCommMap.getOrDefault(key, BigDecimal.ZERO));
            BigDecimal mComm = !showAmounts ? BigDecimal.ZERO
                    : (chargesBased ? payoutMonthlyCharge : monthCommMap.getOrDefault(key, BigDecimal.ZERO));
            result.add(new EmployeeDtos.ServiceCardStats(
                    key,
                    label,
                    true,
                    showAmounts,
                    chargesBased,
                    lArr[0],
                    showAmounts ? todayAmtMap.getOrDefault(key, BigDecimal.ZERO) : BigDecimal.ZERO,
                    tComm,
                    lArr[1],
                    showAmounts ? monthlyAmtMap.getOrDefault(key, BigDecimal.ZERO) : BigDecimal.ZERO,
                    mComm,
                    fArr[0],
                    fArr[1],
                    fArr[2],
                    fArr[3],
                    showAmounts ? filteredAmounts.getOrDefault(key, BigDecimal.ZERO) : BigDecimal.ZERO
            ));
        }
        return result;
    }

    public static String mapCategoryToServiceCardKey(String category) {
        if (category == null) return "OTHER";
        return switch (category.trim().toUpperCase(Locale.ROOT)) {
            case CAT_AEPS -> "AEPS";
            case CAT_PAYOUT -> "PAYOUT";
            case CAT_CMS -> "CMS";
            case CAT_DMT -> "DMT";
            case CAT_BBPS -> "BHARAT_CONNECT";
            default -> "OTHER";
        };
    }

    private String mapCommissionToCardKey(String serviceType, String bbpsCategory) {
        String st = serviceType != null ? serviceType.trim().toUpperCase(Locale.ROOT) : "";
        String cat = bbpsCategory != null ? bbpsCategory.trim().toUpperCase(Locale.ROOT) : "";
        if (st.contains("BBPS") || st.contains("BHARAT") || !cat.isEmpty()) return "BHARAT_CONNECT";
        if (st.contains("AEPS") || st.contains("MINI_STATEMENT") || st.contains("CASH_WITHDRAWAL") || st.contains("MATM")) return "AEPS";
        if (st.contains("CMS")) return "CMS";
        if (st.contains("DMT") || (st.contains("TRANSFER") && !st.contains("WALLET"))) return "DMT";
        if (st.contains("PAYOUT")) return "PAYOUT";
        return "OTHER";
    }

    @Transactional(readOnly = true)
    public Optional<EmployeeDtos.ScopedTransactionItem> findSingleTransactionInScope(
            String transactionId,
            Map<UUID, User> scopedUsers,
            Set<String> allowedCategories
    ) {
        if (transactionId == null || transactionId.isBlank() || scopedUsers == null || scopedUsers.isEmpty()) {
            return Optional.empty();
        }
        MetricsResult all = computeMetrics(scopedUsers, allowedCategories, null, null, "ALL", null, null);
        String target = transactionId.trim();
        return all.transactions().stream()
                .filter(item -> target.equalsIgnoreCase(item.id()) || target.equalsIgnoreCase(item.referenceNo()))
                .findFirst();
    }

    private MetricsResult aggregateItems(
            List<EmployeeDtos.ScopedTransactionItem> items,
            Collection<User> scopedUsers,
            Instant startInstant,
            Instant endInstant
    ) {
        long success = 0;
        long failed = 0;
        long pending = 0;
        BigDecimal volume = BigDecimal.ZERO;

        Map<String, long[]> catCounts = new LinkedHashMap<>();
        Map<String, BigDecimal> catVolume = new LinkedHashMap<>();
        Map<String, long[]> dailyCounts = new TreeMap<>();
        Map<String, BigDecimal> dailyVolume = new TreeMap<>();
        Map<String, Long> dailyOnboarded = new TreeMap<>();

        for (User u : scopedUsers) {
            if (u.getCreatedAt() != null && withinDateRange(u.getCreatedAt(), startInstant, endInstant)) {
                String d = DATE_FMT.format(u.getCreatedAt().atZone(IST).toLocalDate());
                dailyOnboarded.merge(d, 1L, Long::sum);
                dailyCounts.putIfAbsent(d, new long[4]);
                dailyVolume.putIfAbsent(d, BigDecimal.ZERO);
            }
        }

        for (EmployeeDtos.ScopedTransactionItem item : items) {
            BigDecimal amt = item.amount() != null ? item.amount() : BigDecimal.ZERO;
            String st = item.status();
            boolean isSuccess = "SUCCESS".equals(st);
            boolean isPending = "PENDING".equals(st);

            if (isSuccess) {
                success++;
                volume = volume.add(amt);
            } else if (isPending) {
                pending++;
            } else {
                failed++;
            }

            long[] cArr = catCounts.computeIfAbsent(item.category(), k -> new long[4]);
            cArr[0]++;
            if (isSuccess) {
                cArr[1]++;
                catVolume.merge(item.category(), amt, BigDecimal::add);
            } else if (isPending) {
                cArr[3]++;
            } else {
                cArr[2]++;
            }

            if (item.createdAt() != null) {
                String day = DATE_FMT.format(item.createdAt().atZone(IST).toLocalDate());
                long[] dArr = dailyCounts.computeIfAbsent(day, k -> new long[4]);
                dArr[0]++;
                if (isSuccess) {
                    dArr[1]++;
                    dailyVolume.merge(day, amt, BigDecimal::add);
                } else if (isPending) {
                    dArr[3]++;
                } else {
                    dArr[2]++;
                }
            }
        }

        List<EmployeeDtos.ServiceBreakdownItem> breakdown = catCounts.entrySet().stream()
                .map(e -> {
                    long[] arr = e.getValue();
                    return new EmployeeDtos.ServiceBreakdownItem(
                            e.getKey(), arr[0], arr[1], arr[2], arr[3],
                            catVolume.getOrDefault(e.getKey(), BigDecimal.ZERO)
                    );
                })
                .toList();

        List<EmployeeDtos.DateTrendPoint> trend = dailyCounts.entrySet().stream()
                .map(e -> {
                    long[] arr = e.getValue();
                    return new EmployeeDtos.DateTrendPoint(
                            e.getKey(), arr[0], arr[1], arr[2], arr[3],
                            dailyVolume.getOrDefault(e.getKey(), BigDecimal.ZERO),
                            dailyOnboarded.getOrDefault(e.getKey(), 0L)
                    );
                })
                .toList();

        return new MetricsResult(items.size(), success, failed, pending, volume, breakdown, trend, items);
    }

    private MetricsResult emptyResult() {
        return new MetricsResult(0, 0, 0, 0, BigDecimal.ZERO, List.of(), List.of(), List.of());
    }

    private EmployeeDtos.ScopedTransactionItem buildItem(
            String id,
            String ref,
            String serviceType,
            String category,
            BigDecimal amount,
            String status,
            User user,
            String target,
            String remarks,
            Instant createdAt
    ) {
        String role = user != null && user.getRoles() != null && !user.getRoles().isEmpty()
                ? user.getRoles().iterator().next().getName().name() : "RETAILER";
        String state = user != null ? firstNonBlank(user.getStateName(), user.getShopState(), user.getPermState()) : null;
        String city = user != null ? firstNonBlank(user.getCity(), user.getShopCity(), user.getShopDistrict()) : null;
        return new EmployeeDtos.ScopedTransactionItem(
                id,
                ref,
                serviceType,
                category,
                amount != null ? amount : BigDecimal.ZERO,
                status,
                user != null ? user.getId().toString() : null,
                user != null ? (user.getFullName() != null ? user.getFullName() : user.getUsername()) : "N/A",
                user != null ? user.getPartyCode() : null,
                role,
                state,
                city,
                user != null ? user.getZoneName() : null,
                target,
                remarks,
                createdAt
        );
    }

    private String mapTxnCategory(String serviceType) {
        if (serviceType == null) return CAT_OTHER;
        String upper = serviceType.trim().toUpperCase(Locale.ROOT);
        if (upper.contains("AEPS") || upper.contains("MATM")) return CAT_AEPS;
        if (upper.contains("RECHARGE") || "MR".equals(upper) || "DH".equals(upper)) return CAT_RECHARGE;
        if (upper.contains("BBPS") || upper.contains("BHARAT") || upper.contains("CREDIT_CARD") || upper.contains("BILL")) return CAT_BBPS;
        if (upper.contains("CMS")) return CAT_CMS;
        if (upper.contains("DMT") || "TRANSFER".equals(upper) || (upper.contains("TRANSFER") && !upper.contains("WALLET"))) return CAT_DMT;
        if (upper.contains("PAYOUT") || upper.contains("MOVE_TO_BANK")) return CAT_PAYOUT;
        if (upper.contains("WALLET")) return CAT_WALLET;
        return CAT_OTHER;
    }

    private String normalizeStatus(String raw) {
        if (raw == null || raw.isBlank()) return "PENDING";
        String u = raw.trim().toUpperCase(Locale.ROOT);
        if ("SUCCESS".equals(u) || "COMPLETED".equals(u) || "APPROVED".equals(u) || "SETTLED".equals(u)) {
            return "SUCCESS";
        }
        if ("PENDING".equals(u) || "INITIATED".equals(u) || "PROCESSING".equals(u)
                || "IN_PROGRESS".equals(u) || "QR_GENERATED".equals(u)) {
            return "PENDING";
        }
        return "FAILED";
    }

    private boolean withinDateRange(Instant created, Instant start, Instant end) {
        if (created == null) return false;
        if (start != null && created.isBefore(start)) return false;
        if (end != null && created.isAfter(end)) return false;
        return true;
    }

    private boolean matchesSearch(EmployeeDtos.ScopedTransactionItem item, String cleanSearch) {
        if (cleanSearch == null) return true;
        return contains(item.id(), cleanSearch)
                || contains(item.referenceNo(), cleanSearch)
                || contains(item.userName(), cleanSearch)
                || contains(item.userPartyCode(), cleanSearch)
                || contains(item.serviceType(), cleanSearch)
                || contains(item.targetAccountOrMobile(), cleanSearch);
    }

    private boolean contains(String val, String search) {
        return val != null && val.toLowerCase(Locale.ROOT).contains(search);
    }

    private Instant toInstant(LocalDateTime ldt) {
        return ldt == null ? null : ldt.atZone(ZoneId.systemDefault()).toInstant();
    }

    private UUID tryParseUuid(String s) {
        try {
            return s == null ? null : UUID.fromString(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private String firstNonBlank(String... vals) {
        for (String v : vals) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }

    private String maskTail(String value) {
        if (value == null || value.length() <= 4) return value;
        return "XXXX" + value.substring(value.length() - 4);
    }

    public static Instant parseFromInstant(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            LocalDate d = LocalDate.parse(raw.trim().substring(0, 10));
            return d.atStartOfDay(IST).toInstant();
        } catch (Exception e) {
            return null;
        }
    }

    public static Instant parseToInstant(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            LocalDate d = LocalDate.parse(raw.trim().substring(0, 10));
            return d.plusDays(1).atStartOfDay(IST).toInstant().minusMillis(1);
        } catch (Exception e) {
            return null;
        }
    }
}
