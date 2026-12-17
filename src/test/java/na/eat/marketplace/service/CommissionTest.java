package na.eat.marketplace.service;

import na.eat.marketplace.domain.*;
import na.eat.marketplace.repo.FoodItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Monthly commission: what is charged, what isn't, and how unpaid fees are enforced. */
@SpringBootTest
@Transactional
class CommissionTest {

    private static final AtomicInteger SEQ = new AtomicInteger(500);

    @Autowired AccountService accounts;
    @Autowired SellerService sellers;
    @Autowired OrderService orders;
    @Autowired CommissionService commission;
    @Autowired FoodItemRepository foods;
    @Autowired Clock clock;

    Seller seller;
    User customer;
    FoodItem stew;
    YearMonth lastMonth;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        seller = accounts.registerSeller("Cook " + n, null, "0812" + String.format("%06d", n), "password1",
                "Kitchen " + n, SellerType.HOME_COOK, "Katutura", null);
        sellers.addZone(seller, "Wanaheda", new BigDecimal("20"), "test");
        seller.setOffersDelivery(true);
        sellers.verify(seller.getId(), "admin");
        customer = accounts.registerCustomer("Customer " + n, "c" + n + "@test.na", null, "password1");
        stew = new FoodItem();
        stew.setSeller(seller);
        stew.setName("Beef stew");
        stew.setPrice(new BigDecimal("55.00"));
        stew.setPrepMinutes(15);
        foods.save(stew);
        lastMonth = YearMonth.now(clock).minusMonths(1);
    }

    private CustomerOrder order(int qty, boolean delivery) {
        Cart cart = new Cart();
        cart.put(seller.getId(), stew.getId(), qty);
        CheckoutForm form = new CheckoutForm();
        if (delivery) {
            form.setFulfilment(FulfilmentMethod.DELIVERY);
            form.setDeliverySuburb("Wanaheda");
            form.setDeliveryLandmark("Blue gate near the clinic");
        } else {
            form.setPickupTime(orders.earliestPickup(stew.getPrepMinutes()));
        }
        form.setContactPhone("081 999 0000");
        return orders.place(customer, cart, form);
    }

    private CustomerOrder completedLastMonth(int qty, boolean delivery) {
        CustomerOrder o = order(qty, delivery);
        orders.accept(seller, o.getCode());
        orders.startPreparing(seller, o.getCode());
        orders.markReady(seller, o.getCode());
        orders.handOver(seller, o.getCode());
        if (delivery) orders.markDelivered(seller, o.getCode());
        orders.completeBySeller(seller, o.getCode());
        o.setClosedAt(lastMonth.atDay(15).atStartOfDay(clock.getZone()).toInstant());
        return o;
    }

    private CommissionStatement statement() {
        List<CommissionStatement> list = commission.forSeller(seller);
        assertThat(list).hasSize(1);
        return list.getFirst();
    }

    @Test
    void chargesEightPercentOfCompletedFoodSalesOnly() {
        completedLastMonth(2, false);                       // N$ 110 food
        completedLastMonth(1, true);                        // N$ 55 food + N$ 20 delivery, not charged
        CustomerOrder cancelled = order(1, false);
        orders.cancelBySeller(seller, cancelled.getCode(), "Out of gas");  // never charged
        order(1, false);                                    // still open, never charged

        commission.issue(lastMonth);

        CommissionStatement s = statement();
        assertThat(s.getOrderCount()).isEqualTo(2);
        assertThat(s.getSales()).isEqualByComparingTo("165.00");
        assertThat(s.getAmount()).isEqualByComparingTo("13.20");
        assertThat(s.getStatus()).isEqualTo(StatementStatus.DUE);
        assertThat(commission.ordersFor(s)).hasSize(2);

        // Running again doesn't bill twice.
        commission.issue(lastMonth);
        assertThat(commission.forSeller(seller)).hasSize(1);
    }

    @Test
    void ordersCompletedThisMonthWaitForNextStatement() {
        CustomerOrder o = completedLastMonth(1, false);
        o.setClosedAt(clock.instant());
        commission.issue(lastMonth);
        assertThat(commission.forSeller(seller)).isEmpty();
        assertThat(commission.thisMonth(seller).commission()).isEqualByComparingTo("4.40");
        assertThatThrownBy(() -> commission.issue(YearMonth.now(clock))).isInstanceOf(BusinessException.class);
    }

    @Test
    void overdueFeesCanHoldTheShopUntilPaid() {
        completedLastMonth(1, false);
        commission.issue(lastMonth);
        CommissionStatement s = statement();

        assertThatThrownBy(() -> commission.hold(seller.getId(), "admin"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("no overdue fees");

        s.setDueDate(LocalDate.now(clock).minusDays(1));
        assertThat(commission.remindOverdue()).isGreaterThanOrEqualTo(1);
        assertThat(s.getRemindedAt()).isNotNull();

        commission.hold(seller.getId(), "admin");
        assertThat(seller.isOpenForOrders()).isFalse();
        assertThatThrownBy(() -> order(1, false)).isInstanceOf(BusinessException.class);

        commission.markPaid(s.getId(), "BW-889", "admin");
        assertThat(s.getStatus()).isEqualTo(StatementStatus.PAID);
        assertThat(seller.isFeesHold()).isFalse();
        assertThat(seller.isOpenForOrders()).isTrue();
    }

    @Test
    void handedOverOrdersCompleteThemselvesSoTheyAreBilled() {
        CustomerOrder o = order(1, false);
        orders.accept(seller, o.getCode());
        orders.startPreparing(seller, o.getCode());
        orders.markReady(seller, o.getCode());
        orders.handOver(seller, o.getCode());
        assertThat(o.getHandedOverAt()).isNotNull();

        orders.autoCompleteHandedOver();
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PICKED_UP);

        o.setHandedOverAt(Instant.now(clock).minus(Duration.ofHours(49)));
        orders.autoCompleteHandedOver();
        assertThat(o.getStatus()).isEqualTo(OrderStatus.COMPLETED);
    }
}
