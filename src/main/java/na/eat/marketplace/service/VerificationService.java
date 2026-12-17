package na.eat.marketplace.service;

import na.eat.marketplace.domain.*;
import na.eat.marketplace.repo.VerificationDocumentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Seller verification: the ID, kitchen photos and optional health certificate a seller uploads, and
 * the checklist an admin completes before a shop goes live. Files are kept in a private folder and
 * are only ever served to admins and to the seller who uploaded them.
 */
@Service
@Transactional(readOnly = true)
public class VerificationService {

    public static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    public static final int MAX_DOCUMENTS = 10;

    private final VerificationDocumentRepository documents;
    private final SellerService sellers;
    private final AuditService audit;
    private final NotificationService notifications;
    private final Clock clock;
    private final Path privateDir;

    public VerificationService(VerificationDocumentRepository documents, SellerService sellers, AuditService audit,
                               NotificationService notifications, Clock clock,
                               @Value("${eatna.private-dir:data/private}") String privateDir) {
        this.documents = documents;
        this.sellers = sellers;
        this.audit = audit;
        this.notifications = notifications;
        this.clock = clock;
        this.privateDir = Path.of(privateDir).toAbsolutePath().normalize();
    }

    public record Checklist(boolean idMatches, boolean phoneConfirmed, boolean kitchenOk, LocalDate certificateExpires) {
    }

    public record StoredFile(Path path, String contentType, String fileName) {
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    public List<VerificationDocument> documents(Seller seller) {
        return documents.findBySellerOrderByKindAscUploadedAtAsc(seller);
    }

    // ------------------------------------------------------------------ sign-up

    /** Checks the sign-up files before the account is created, so a bad file never leaves a half-made account. */
    public void checkSignUpFiles(MultipartFile idDocument, MultipartFile[] kitchenPhotos, MultipartFile healthCertificate) {
        if (isEmpty(idDocument)) throw new BusinessException("Add a photo or scan of your ID or passport.");
        List<MultipartFile> photos = present(kitchenPhotos);
        if (photos.isEmpty()) throw new BusinessException("Add at least one photo of your kitchen or stall.");
        if (photos.size() > 3) throw new BusinessException("Add up to 3 kitchen or stall photos.");
        detectType(idDocument, DocumentKind.ID_DOCUMENT);
        for (MultipartFile p : photos) detectType(p, DocumentKind.KITCHEN_PHOTO);
        if (!isEmpty(healthCertificate)) detectType(healthCertificate, DocumentKind.HEALTH_CERTIFICATE);
    }

    @Transactional
    public void storeSignUpFiles(Seller seller, MultipartFile idDocument, MultipartFile[] kitchenPhotos,
                                 MultipartFile healthCertificate, String actor) {
        store(seller, DocumentKind.ID_DOCUMENT, idDocument, actor);
        for (MultipartFile p : present(kitchenPhotos)) store(seller, DocumentKind.KITCHEN_PHOTO, p, actor);
        if (!isEmpty(healthCertificate)) store(seller, DocumentKind.HEALTH_CERTIFICATE, healthCertificate, actor);
    }

    // ------------------------------------------------------------------ seller

    /** Adds a document. Once verified, a seller can only add a health certificate (to earn the badge). */
    @Transactional
    public VerificationDocument upload(Seller seller, DocumentKind kind, MultipartFile file, String actor) {
        if (kind == null) throw new BusinessException("Choose what kind of document this is.");
        if (isEmpty(file)) throw new BusinessException("Choose a file to upload.");
        if (seller.getStatus() == SellerStatus.VERIFIED && kind != DocumentKind.HEALTH_CERTIFICATE) {
            throw new BusinessException("You're already verified. You can still add a health certificate.");
        }
        if (seller.getStatus() == SellerStatus.SUSPENDED) throw new BusinessException("Your shop is suspended. Contact Eat.na.");
        if (documents.countBySeller(seller) >= MAX_DOCUMENTS) {
            throw new BusinessException("You've uploaded " + MAX_DOCUMENTS + " files already. Remove one first.");
        }
        VerificationDocument d = store(seller, kind, file, actor);
        if (kind == DocumentKind.HEALTH_CERTIFICATE && seller.getStatus() == SellerStatus.VERIFIED) {
            audit.log(actor, "HEALTH_CERTIFICATE_ADDED", "Seller", seller.getId(), "waiting for an admin to check it");
        }
        return d;
    }

    /** Removing is only possible before verification, so the record of what was checked stays complete. */
    @Transactional
    public void remove(Seller seller, Long documentId, String actor) {
        VerificationDocument d = own(seller, documentId);
        if (seller.getStatus() == SellerStatus.VERIFIED) throw new BusinessException("Documents can't be removed after verification.");
        documents.delete(d);
        try {
            Files.deleteIfExists(file(d));
        } catch (IOException ignored) {
            // The database row is gone; a leftover file is harmless and unreachable.
        }
        audit.log(actor, "VERIFICATION_DOCUMENT_REMOVED", "Seller", seller.getId(), d.getKind().name());
    }

    /** After a rejection the seller fixes what was wrong and asks for another review. */
    @Transactional
    public void resubmit(Seller seller, String actor) {
        if (seller.getStatus() != SellerStatus.REJECTED) throw new BusinessException("Your shop isn't waiting on a new review.");
        requireDocuments(seller);
        seller.setStatus(SellerStatus.PENDING_REVIEW);
        seller.setStatusNote(null);
        audit.log(actor, "SELLER_RESUBMITTED", "Seller", seller.getId(), seller.getName());
    }

    public StoredFile openForSeller(Seller seller, Long documentId) {
        return open(own(seller, documentId));
    }

    // ------------------------------------------------------------------ admin

    public StoredFile openForAdmin(Long sellerId, Long documentId) {
        VerificationDocument d = documents.findById(documentId)
                .filter(x -> x.getSeller().getId().equals(sellerId))
                .orElseThrow(() -> new NotFoundException("Document not found"));
        return open(d);
    }

    /** Verifies a seller only once the documents are in and every check on the list is ticked. */
    @Transactional
    public void verify(Long sellerId, Checklist checks, String admin) {
        Seller seller = sellers.get(sellerId);
        if (seller.getStatus() != SellerStatus.PENDING_REVIEW && seller.getStatus() != SellerStatus.REJECTED) {
            throw new BusinessException(seller.getName() + " is " + seller.getStatus().getLabel().toLowerCase() + ".");
        }
        requireDocuments(seller);
        if (!checks.idMatches() || !checks.phoneConfirmed() || !checks.kitchenOk()) {
            throw new BusinessException("Tick every check before verifying. If something doesn't check out, reject with a reason instead.");
        }
        seller.setIdChecked(true);
        seller.setPhoneChecked(true);
        seller.setKitchenChecked(true);
        seller.setVerifiedBy(admin);
        if (checks.certificateExpires() != null) applyCertificate(seller, checks.certificateExpires(), admin);
        sellers.verify(sellerId, admin);
    }

    /** Records that an admin has seen a valid health certificate, which shows a badge to customers. */
    @Transactional
    public void confirmCertificate(Long sellerId, LocalDate expires, String admin) {
        Seller seller = sellers.get(sellerId);
        if (expires == null) throw new BusinessException("Enter the date the certificate is valid until.");
        applyCertificate(seller, expires, admin);
        notifications.notify(seller.getOwner(), "Your health certificate is checked. Customers now see it on your shop.", "/seller/verification");
    }

    @Transactional
    public void clearCertificate(Long sellerId, String admin) {
        Seller seller = sellers.get(sellerId);
        seller.setHealthCertificateExpires(null);
        audit.log(admin, "HEALTH_CERTIFICATE_CLEARED", "Seller", seller.getId(), null);
    }

    // ------------------------------------------------------------------ helpers

    private void applyCertificate(Seller seller, LocalDate expires, String admin) {
        if (!documents.existsBySellerAndKind(seller, DocumentKind.HEALTH_CERTIFICATE)) {
            throw new BusinessException("There's no health certificate uploaded to check.");
        }
        if (expires.isBefore(today())) throw new BusinessException("That certificate has expired.");
        seller.setHealthCertificateExpires(expires);
        audit.log(admin, "HEALTH_CERTIFICATE_CHECKED", "Seller", seller.getId(), "valid until " + expires);
    }

    private void requireDocuments(Seller seller) {
        if (!documents.existsBySellerAndKind(seller, DocumentKind.ID_DOCUMENT)) {
            throw new BusinessException("An ID or passport must be uploaded first.");
        }
        if (!documents.existsBySellerAndKind(seller, DocumentKind.KITCHEN_PHOTO)) {
            throw new BusinessException("At least one kitchen or stall photo must be uploaded first.");
        }
    }

    private VerificationDocument store(Seller seller, DocumentKind kind, MultipartFile file, String actor) {
        FileType type = detectType(file, kind);
        String name = UUID.randomUUID() + type.extension;
        try {
            Files.createDirectories(privateDir);
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, privateDir.resolve(name));
            }
        } catch (IOException e) {
            throw new BusinessException("The file couldn't be saved. Please try again.");
        }
        VerificationDocument d = new VerificationDocument();
        d.setSeller(seller);
        d.setKind(kind);
        d.setStoredName(name);
        d.setOriginalName(cleanName(file.getOriginalFilename()));
        d.setContentType(type.contentType);
        d.setSize(file.getSize());
        d.setUploadedAt(clock.instant());
        documents.save(d);
        audit.log(actor, "VERIFICATION_DOCUMENT_ADDED", "Seller", seller.getId(), kind.name());
        return d;
    }

    private VerificationDocument own(Seller seller, Long documentId) {
        return documents.findById(documentId)
                .filter(d -> d.getSeller().getId().equals(seller.getId()))
                .orElseThrow(() -> new NotFoundException("Document not found"));
    }

    private StoredFile open(VerificationDocument d) {
        Path path = file(d);
        if (!Files.isReadable(path)) throw new NotFoundException("The file is missing");
        return new StoredFile(path, d.getContentType(), d.getOriginalName() != null ? d.getOriginalName() : d.getStoredName());
    }

    private Path file(VerificationDocument d) {
        return privateDir.resolve(d.getStoredName());
    }

    private enum FileType {
        JPEG("image/jpeg", ".jpg"), PNG("image/png", ".png"), WEBP("image/webp", ".webp"), PDF("application/pdf", ".pdf");

        final String contentType;
        final String extension;

        FileType(String contentType, String extension) {
            this.contentType = contentType;
            this.extension = extension;
        }
    }

    /** Trusts the file's first bytes, not the name or the type the browser claims. */
    private static FileType detectType(MultipartFile file, DocumentKind kind) {
        if (file.getSize() > MAX_FILE_BYTES) throw new BusinessException("Files must be under 5 MB.");
        byte[] head = new byte[12];
        int n;
        try (InputStream in = file.getInputStream()) {
            n = in.readNBytes(head, 0, head.length);
        } catch (IOException e) {
            throw new BusinessException("The file couldn't be read. Please try again.");
        }
        FileType type = null;
        if (n >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) type = FileType.JPEG;
        else if (n >= 8 && Arrays.equals(Arrays.copyOf(head, 8), new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'})) type = FileType.PNG;
        else if (n >= 12 && ascii(head, 0, 4).equals("RIFF") && ascii(head, 8, 4).equals("WEBP")) type = FileType.WEBP;
        else if (n >= 4 && ascii(head, 0, 4).equals("%PDF")) type = FileType.PDF;

        if (type == null) throw new BusinessException("Upload a JPG, PNG or WebP photo" + (kind == DocumentKind.KITCHEN_PHOTO ? "." : ", or a PDF."));
        if (type == FileType.PDF && kind == DocumentKind.KITCHEN_PHOTO) throw new BusinessException("Kitchen photos must be JPG, PNG or WebP.");
        return type;
    }

    private static String ascii(byte[] bytes, int from, int length) {
        return new String(bytes, from, length, StandardCharsets.ISO_8859_1);
    }

    private static boolean isEmpty(MultipartFile f) {
        return f == null || f.isEmpty();
    }

    private static List<MultipartFile> present(MultipartFile[] files) {
        return files == null ? List.of() : Arrays.stream(files).filter(f -> !isEmpty(f)).toList();
    }

    private static String cleanName(String name) {
        if (name == null || name.isBlank()) return null;
        String unix = name.replace('\\', '/');
        String base = unix.substring(unix.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"]", "");
        if (base.isBlank()) return null;
        return base.length() > 160 ? base.substring(base.length() - 160) : base;
    }
}
