package na.eat.marketplace.service;

import na.eat.marketplace.domain.*;
import na.eat.marketplace.repo.CommissionStatementRepository;
import na.eat.marketplace.repo.OrderRepository;
import na.eat.marketplace.repo.SellerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.List;

/**
 * Eat.na's revenue: a monthly statement per seller charging a commission on the food subtotal of
 * orders completed that month. Sellers pay outside the app; an admin records the payment.
 */
@Service
@Transactional(readOnly = true)
public class CommissionService {

    private static final Logger log = LoggerFactory.getLogger(CommissionService.class);

    private final CommissionStatementRepository statements;
    private final OrderRepository orders;
    private final SellerRepository sellers;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;
    private final BigDecimal rate;
    private final int graceDays;
    private final String paymentInstructions;

    public CommissionService(CommissionStatementRepository statements, OrderRepository orders, SellerRepository sellers,
                             NotificationService notifications, AuditService audit, Clock clock,
                             @Value("${eatna.commission.rate:0.08}") BigDecimal rate,
                             @Value("${eatna.commission.grace-days:14}") int graceDays,
                             @Value("${eatna.commission.payment-instructions:}") String paymentInstructions) {
        this.statements = statements;
        this.orders = orders;
        this.sellers = sellers;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
        this.rate = rate;
        this.graceDays = graceDays;
        this.paymentInstructions = paymentInstructions;
    }

    public BigDecimal rate() {
        return rate;
    }

    public String ratePercent() {
        return rate.movePointRight(2).stripTrailingZeros().toPlainString() + "%";
    }

    public String paymentInstructions() {
        return paymentInstructions;
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    public BigDecimal commissionOn(BigDecimal sales) {
        return sales.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ reading

    public record Running(YearMonth month, List<CustomerOrder> orders, BigDecimal sales, BigDecimal commission) {
    }

    /** The current month so far, so sellers are never surprised by the bill. */
    public Running thisMonth(Seller seller) {
        YearMonth month = YearMonth.now(clock);
        List<CustomerOrder> list = completedIn(seller, month);
        BigDecimal sales = sum(list);
        return new Running(month, list, sales, commissionOn(sales));
    }

    public List<CommissionStatement> forSeller(Seller seller) {
        return statements.findBySellerOrderByPeriodStartDesc(seller);
    }

    public List<CommissionStatement> all() {
        return statements.findAllByOrderByPeriodStartDescIdAsc();
    }

    public CommissionStatement get(Long id) {
        return statements.findById(id).orElseThrow(() -> new NotFoundException("Statement not found"));
    }

    /** The orders a statement charges for, recomputed so sellers can check every line. */
    public List<CustomerOrder> ordersFor(CommissionStatement s) {
        return completedIn(s.getSeller(), s.getPeriod());
    }

    public boolean hasOverdue(Seller seller) {
        return statements.existsBySellerAndStatusAndDueDateBefore(seller, StatementStatus.DUE, today());
    }

    // ------------------------------------------------------------------ issuing

    /** Creates the statements for a finished month. Safe to run repeatedly: existing statements are left alone. */
    @Transactional
    public int issue(YearMonth period) {
        if (!period.isBefore(YearMonth.now(clock))) throw new BusinessException("Statements can only be issued for a finished month.");
        int issued = 0;
        for (Seller seller : sellers.findAll()) {
            if (statements.existsBySellerAndPeriodStart(seller, period.atDay(1))) continue;
            List<CustomerOrder> list = completedIn(seller, period);
            if (list.isEmpty()) continue;
            CommissionStatement s = new CommissionStatement();
            s.setSeller(seller);
            s.setPeriodStart(period.atDay(1));
            s.setOrderCount(list.size());
            s.setSales(sum(list));
            s.setRate(rate);
            s.setAmount(commissionOn(s.getSales()));
            s.setIssuedAt(clock.instant());
            s.setDueDate(today().plusDays(graceDays));
            statements.save(s);
            issued++;
            audit.log("System", "FEE_ISSUED", "Seller", seller.getId(), s.getReference() + " " + s.getAmount());
            notifications.notify(seller.getOwner(), "Your Eat.na fees for " + s.getPeriodLabel() + " are N$ " + s.getAmount()
                    + " (" + ratePercent() + " of N$ " + s.getSales() + "). Please pay by " + s.getDueDate() + ".", "/seller/fees");
        }
        if (issued > 0) log.info("Issued {} commission statement(s) for {}", issued, period);
        return issued;
    }

    /** One reminder per statement once it passes its due date; admins are told who to follow up. */
    @Transactional
    public int remindOverdue() {
        int sent = 0;
        for (CommissionStatement s : statements.findByStatusAndDueDateBefore(StatementStatus.DUE, today())) {
            if (s.getRemindedAt() != null) continue;
            s.setRemindedAt(clock.instant());
            notifications.notify(s.getSeller().getOwner(), "Your Eat.na fees for " + s.getPeriodLabel() + " (N$ " + s.getAmount()
                    + ") are overdue. Please pay now to keep your shop open.", "/seller/fees");
            sent++;
        }
        return sent;
    }

    // ------------------------------------------------------------------ admin

    @Transactional
    public void markPaid(Long id, String reference, String admin) {
        CommissionStatement s = get(id);
        if (s.getStatus() != StatementStatus.DUE) throw new BusinessException("This statement is already " + s.getStatus().getLabel().toLowerCase() + ".");
        s.setStatus(StatementStatus.PAID);
        s.setPaidAt(clock.instant());
        s.setNote(reference == null || reference.isBlank() ? null : reference.trim());
        audit.log(admin, "FEE_PAID", "Seller", s.getSeller().getId(), s.getReference() + " " + s.getAmount());
        notifications.notify(s.getSeller().getOwner(), "Thank you. Your Eat.na fees for " + s.getPeriodLabel() + " are paid.", "/seller/fees");
        liftHoldIfSettled(s.getSeller(), admin);
    }

    @Transactional
    public void waive(Long id, String reason, String admin) {
        CommissionStatement s = get(id);
        if (s.getStatus() != StatementStatus.DUE) throw new BusinessException("This statement is already " + s.getStatus().getLabel().toLowerCase() + ".");
        if (reason == null || reason.isBlank()) throw new BusinessException("Give a reason for waiving the fees.");
        s.setStatus(StatementStatus.WAIVED);
        s.setNote(reason.trim());
        audit.log(admin, "FEE_WAIVED", "Seller", s.getSeller().getId(), s.getReference() + ": " + reason.trim());
        notifications.notify(s.getSeller().getOwner(), "Your Eat.na fees for " + s.getPeriodLabel() + " were waived.", "/seller/fees");
        liftHoldIfSettled(s.getSeller(), admin);
    }

    /** Hides the shop and stops new orders until the overdue fees are paid. */
    @Transactional
    public void hold(Long sellerId, String admin) {
        Seller seller = sellers.findById(sellerId).orElseThrow(() -> new NotFoundException("Seller not found"));
        if (!hasOverdue(seller)) throw new BusinessException(seller.getName() + " has no overdue fees.");
        seller.setFeesHold(true);
        audit.log(admin, "FEE_HOLD", "Seller", seller.getId(), seller.getName());
        notifications.notify(seller.getOwner(), "Your shop is on hold because your Eat.na fees are overdue. It reopens as soon as they're paid.", "/seller/fees");
    }

    @Transactional
    public void releaseHold(Long sellerId, String admin) {
        Seller seller = sellers.findById(sellerId).orElseThrow(() -> new NotFoundException("Seller not found"));
        release(seller, admin);
    }

    private void liftHoldIfSettled(Seller seller, String admin) {
        if (seller.isFeesHold() && !hasOverdue(seller)) release(seller, admin);
    }

    private void release(Seller seller, String admin) {
        if (!seller.isFeesHold()) return;
        seller.setFeesHold(false);
        audit.log(admin, "FEE_HOLD_LIFTED", "Seller", seller.getId(), seller.getName());
        notifications.notify(seller.getOwner(), "Your shop is open for orders again.", "/seller");
    }

    // ------------------------------------------------------------------ helpers

    private List<CustomerOrder> completedIn(Seller seller, YearMonth month) {
        ZoneId zone = clock.getZone();
        return orders.findCompletedBetween(seller, month.atDay(1).atStartOfDay(zone).toInstant(),
                month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant());
    }

    private static BigDecimal sum(List<CustomerOrder> list) {
        return list.stream().map(CustomerOrder::getSubtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
