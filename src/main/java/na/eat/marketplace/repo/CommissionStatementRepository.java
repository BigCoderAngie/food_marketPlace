package na.eat.marketplace.repo;

import na.eat.marketplace.domain.CommissionStatement;
import na.eat.marketplace.domain.Seller;
import na.eat.marketplace.domain.StatementStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface CommissionStatementRepository extends JpaRepository<CommissionStatement, Long> {

    List<CommissionStatement> findBySellerOrderByPeriodStartDesc(Seller seller);

    List<CommissionStatement> findAllByOrderByPeriodStartDescIdAsc();

    boolean existsBySellerAndPeriodStart(Seller seller, LocalDate periodStart);

    List<CommissionStatement> findByStatusAndDueDateBefore(StatementStatus status, LocalDate date);

    boolean existsBySellerAndStatusAndDueDateBefore(Seller seller, StatementStatus status, LocalDate date);
}
