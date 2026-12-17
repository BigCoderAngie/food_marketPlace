package na.eat.marketplace.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * What a seller owes Eat.na for one calendar month: a commission on the food subtotal of orders
 * completed that month. Delivery fees and failed orders are never charged.
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"seller_id", "period_start"}))
@Getter
@Setter
public class CommissionStatement {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "seller_id")
    private Seller seller;

    /** First day of the month this statement covers. */
    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    private int orderCount;

    /** Food subtotal of the completed orders, excluding delivery. */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal sales;

    /** Rate at the time of issue, e.g. 0.0800, so later rate changes don't rewrite old bills. */
    @Column(nullable = false, precision = 5, scale = 4)
    private BigDecimal rate;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private StatementStatus status = StatementStatus.DUE;

    @Column(nullable = false)
    private Instant issuedAt;

    @Column(nullable = false)
    private LocalDate dueDate;

    private Instant paidAt;

    /** Payment reference, or the reason when waived. */
    @Column(length = 200)
    private String note;

    /** When the overdue reminder went out, so it is only sent once. */
    private Instant remindedAt;

    public YearMonth getPeriod() {
        return YearMonth.from(periodStart);
    }

    public String getPeriodLabel() {
        return MONTH.format(periodStart);
    }

    /** Reference the seller puts on their payment, e.g. FEE-12-202610. */
    public String getReference() {
        return "FEE-" + seller.getId() + "-" + periodStart.getYear() + String.format("%02d", periodStart.getMonthValue());
    }

    public String getRatePercent() {
        return rate.movePointRight(2).stripTrailingZeros().toPlainString() + "%";
    }

    /** One order's share of the fee, for the breakdown sellers see. */
    public BigDecimal feeOn(BigDecimal subtotal) {
        return subtotal.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    public boolean isOverdue(LocalDate today) {
        return status == StatementStatus.DUE && today.isAfter(dueDate);
    }
}
