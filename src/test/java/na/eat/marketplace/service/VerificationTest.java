package na.eat.marketplace.service;

import na.eat.marketplace.domain.*;
import na.eat.marketplace.repo.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Seller verification: documents at sign-up, kept private, and the admin checklist before a shop goes live. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "eatna.private-dir=target/test-private")
class VerificationTest {

    private static final AtomicInteger SEQ = new AtomicInteger(700);
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
    private static final byte[] PDF = "%PDF-1.4 test certificate".getBytes();

    @Autowired MockMvc mvc;
    @Autowired AccountService accounts;
    @Autowired SellerService sellers;
    @Autowired VerificationService verification;
    @Autowired UserRepository users;

    private static MockMultipartFile file(String field, String name, String type, byte[] bytes) {
        return new MockMultipartFile(field, name, type, bytes);
    }

    private Seller newSeller() {
        int n = SEQ.incrementAndGet();
        return accounts.registerSeller("Cook " + n, null, "0813" + String.format("%06d", n), "password1",
                "Kitchen " + n, SellerType.HOME_COOK, "Katutura", null);
    }

    private void addRequiredDocuments(Seller s) {
        verification.upload(s, DocumentKind.ID_DOCUMENT, file("file", "id.jpg", "image/jpeg", JPEG), "seller");
        verification.upload(s, DocumentKind.KITCHEN_PHOTO, file("file", "kitchen.png", "image/png", PNG), "seller");
    }

    private static VerificationService.Checklist allChecked(LocalDate certificate) {
        return new VerificationService.Checklist(true, true, true, certificate);
    }

    @Test
    void signUpStoresDocumentsThatOnlyAdminsCanOpen() throws Exception {
        int n = SEQ.incrementAndGet();
        String email = "seller" + n + "@test.na";
        mvc.perform(multipart("/register/seller")
                        .file(file("idDocument", "my id.jpg", "image/jpeg", JPEG))
                        .file(file("kitchenPhotos", "kitchen.png", "image/png", PNG))
                        .file(file("healthCertificate", "certificate.pdf", "application/pdf", PDF))
                        .param("name", "Selma Nghipandulwa").param("email", email).param("password", "password1")
                        .param("businessName", "Selma's Kitchen " + n).param("suburb", "Katutura")
                        .with(csrf()))
                .andExpect(redirectedUrl("/seller?welcome"));

        Seller s = sellers.forOwner(users.findByEmailIgnoreCase(email).orElseThrow());
        List<VerificationDocument> docs = verification.documents(s);
        assertThat(docs).extracting(VerificationDocument::getKind)
                .containsExactlyInAnyOrder(DocumentKind.ID_DOCUMENT, DocumentKind.KITCHEN_PHOTO, DocumentKind.HEALTH_CERTIFICATE);
        assertThat(s.getStatus()).isEqualTo(SellerStatus.PENDING_REVIEW);

        String url = "/admin/sellers/" + s.getId() + "/documents/" + docs.getFirst().getId();
        mvc.perform(get(url)).andExpect(status().is3xxRedirection());
        mvc.perform(get(url).with(user("someone").roles("CUSTOMER"))).andExpect(status().isForbidden());
        mvc.perform(get(url).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.startsWith("sandbox")));
    }

    @Test
    void signUpWithoutIdIsRefusedAndNoAccountIsMade() throws Exception {
        int n = SEQ.incrementAndGet();
        String email = "noid" + n + "@test.na";
        mvc.perform(multipart("/register/seller")
                        .file(file("kitchenPhotos", "kitchen.png", "image/png", PNG))
                        .param("name", "No Id").param("email", email).param("password", "password1")
                        .param("businessName", "No Id Kitchen " + n).param("suburb", "Katutura")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("error", org.hamcrest.Matchers.containsString("ID")));
        assertThat(users.existsByEmailIgnoreCase(email)).isFalse();
    }

    @Test
    void aProgramDisguisedAsAPhotoIsRefused() {
        Seller s = newSeller();
        byte[] exe = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0, 4, 0, 0, 0};
        assertThatThrownBy(() -> verification.upload(s, DocumentKind.ID_DOCUMENT, file("file", "id.jpg", "image/jpeg", exe), "seller"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> verification.upload(s, DocumentKind.KITCHEN_PHOTO, file("file", "k.pdf", "application/pdf", PDF), "seller"))
                .isInstanceOf(BusinessException.class);
        assertThat(verification.documents(s)).isEmpty();
    }

    @Test
    void verifyingNeedsTheDocumentsAndEveryCheck() {
        Seller s = newSeller();
        assertThatThrownBy(() -> verification.verify(s.getId(), allChecked(null), "admin"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("ID");

        addRequiredDocuments(s);
        assertThatThrownBy(() -> verification.verify(s.getId(), new VerificationService.Checklist(true, false, true, null), "admin"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Tick every check");
        assertThat(s.getStatus()).isEqualTo(SellerStatus.PENDING_REVIEW);

        verification.verify(s.getId(), allChecked(null), "admin@eat.na");
        assertThat(s.getStatus()).isEqualTo(SellerStatus.VERIFIED);
        assertThat(s.isPublic()).isTrue();
        assertThat(s.getVerifiedBy()).isEqualTo("admin@eat.na");
        assertThat(s.isIdChecked() && s.isPhoneChecked() && s.isKitchenChecked()).isTrue();
        assertThat(s.hasHealthCertificateOn(verification.today())).isFalse();
    }

    @Test
    void healthCertificateIsOptionalAndEarnsABadgeOnceChecked() {
        Seller s = newSeller();
        addRequiredDocuments(s);
        verification.verify(s.getId(), allChecked(null), "admin");

        // After verification: no swapping the ID, no removing what was checked, but a certificate can be added.
        assertThatThrownBy(() -> verification.upload(s, DocumentKind.ID_DOCUMENT, file("file", "id2.jpg", "image/jpeg", JPEG), "seller"))
                .isInstanceOf(BusinessException.class);
        Long idDoc = verification.documents(s).getFirst().getId();
        assertThatThrownBy(() -> verification.remove(s, idDoc, "seller")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> verification.confirmCertificate(s.getId(), verification.today().plusYears(1), "admin"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("no health certificate");

        verification.upload(s, DocumentKind.HEALTH_CERTIFICATE, file("file", "cert.pdf", "application/pdf", PDF), "seller");
        assertThatThrownBy(() -> verification.confirmCertificate(s.getId(), verification.today().minusDays(1), "admin"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("expired");

        LocalDate until = verification.today().plusMonths(6);
        verification.confirmCertificate(s.getId(), until, "admin");
        assertThat(s.hasHealthCertificateOn(verification.today())).isTrue();
        assertThat(s.hasHealthCertificateOn(until.plusDays(1))).isFalse();
    }

    @Test
    void aRejectedSellerCanFixTheirDocumentsAndAskAgain() {
        Seller s = newSeller();
        addRequiredDocuments(s);
        sellers.reject(s.getId(), "The ID photo is too blurry", "admin");
        assertThat(s.getStatus()).isEqualTo(SellerStatus.REJECTED);

        Long blurry = verification.documents(s).stream()
                .filter(d -> d.getKind() == DocumentKind.ID_DOCUMENT).findFirst().orElseThrow().getId();
        verification.remove(s, blurry, "seller");
        assertThatThrownBy(() -> verification.resubmit(s, "seller")).isInstanceOf(BusinessException.class);

        verification.upload(s, DocumentKind.ID_DOCUMENT, file("file", "clear-id.jpg", "image/jpeg", JPEG), "seller");
        verification.resubmit(s, "seller");
        assertThat(s.getStatus()).isEqualTo(SellerStatus.PENDING_REVIEW);
        assertThat(s.getStatusNote()).isNull();
    }

    @Test
    void sellersCanOnlyOpenTheirOwnDocuments() {
        Seller a = newSeller();
        Seller b = newSeller();
        addRequiredDocuments(a);
        Long docOfA = verification.documents(a).getFirst().getId();
        assertThat(verification.openForSeller(a, docOfA).contentType()).isEqualTo("image/jpeg");
        assertThatThrownBy(() -> verification.openForSeller(b, docOfA)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> verification.openForAdmin(b.getId(), docOfA)).isInstanceOf(NotFoundException.class);
    }
}
