package na.eat.marketplace.service;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.YearMonth;

/**
 * Issues last month's commission statements and sends overdue reminders. Runs daily and at startup,
 * so a server that was down on the 1st still catches up.
 */
@Component
public class CommissionJob {

    private final CommissionService commission;
    private final Clock clock;

    public CommissionJob(CommissionService commission, Clock clock) {
        this.commission = commission;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "${eatna.commission.cron:0 0 6 * * *}", zone = "${eatna.timezone:Africa/Windhoek}")
    public void run() {
        commission.issue(YearMonth.now(clock).minusMonths(1));
        commission.remindOverdue();
    }
}
