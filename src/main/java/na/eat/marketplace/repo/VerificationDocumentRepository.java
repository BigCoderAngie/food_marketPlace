package na.eat.marketplace.repo;

import na.eat.marketplace.domain.DocumentKind;
import na.eat.marketplace.domain.Seller;
import na.eat.marketplace.domain.VerificationDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VerificationDocumentRepository extends JpaRepository<VerificationDocument, Long> {

    List<VerificationDocument> findBySellerOrderByKindAscUploadedAtAsc(Seller seller);

    boolean existsBySellerAndKind(Seller seller, DocumentKind kind);

    long countBySeller(Seller seller);
}
