package na.eat.marketplace.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * A file a seller uploaded to be verified. The file itself lives in the private folder
 * (eatna.private-dir), never under /uploads: only admins and the seller can open it.
 */
@Entity
@Getter
@Setter
public class VerificationDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private Seller seller;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DocumentKind kind;

    /** Random file name inside the private folder. */
    @Column(nullable = false, unique = true, length = 80)
    private String storedName;

    /** The name the file had on the seller's phone or computer, shown to admins. */
    @Column(length = 160)
    private String originalName;

    @Column(nullable = false, length = 40)
    private String contentType;

    private long size;

    @Column(nullable = false)
    private Instant uploadedAt = Instant.now();

    public boolean isImage() {
        return contentType.startsWith("image/");
    }
}
