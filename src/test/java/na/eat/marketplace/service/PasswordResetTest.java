package na.eat.marketplace.service;

import na.eat.marketplace.config.AppUserDetails;
import na.eat.marketplace.domain.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Forgotten passwords: an admin gives out a temporary one, and the user must choose their own. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PasswordResetTest {

    private static final AtomicInteger SEQ = new AtomicInteger(900);

    @Autowired MockMvc mvc;
    @Autowired AccountService accounts;
    @Autowired PasswordEncoder encoder;

    private User newCustomer() {
        int n = SEQ.incrementAndGet();
        return accounts.registerCustomer("Customer " + n, "reset" + n + "@test.na", null, "original1");
    }

    @Test
    void temporaryPasswordWorksOnceAndMustBeReplaced() throws Exception {
        User u = newCustomer();
        String temp = accounts.resetPassword(u.getId(), -1L, "admin");

        assertThat(temp).matches("[a-z2-9]{5}-[a-z2-9]{5}");
        assertThat(encoder.matches("original1", u.getPasswordHash())).isFalse();
        assertThat(encoder.matches(temp, u.getPasswordHash())).isTrue();
        assertThat(u.isMustChangePassword()).isTrue();

        // Every page sends them to choose a new password first.
        AppUserDetails login = new AppUserDetails(u);
        mvc.perform(get("/orders").with(user(login))).andExpect(redirectedUrl("/account/password"));
        mvc.perform(get("/").with(user(login))).andExpect(redirectedUrl("/account/password"));
        mvc.perform(get("/account/password").with(user(login))).andExpect(status().isOk());

        assertThatThrownBy(() -> accounts.changePassword(u.getId(), "wrong", "newpassword1", "newpassword1"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("current password");
        assertThatThrownBy(() -> accounts.changePassword(u.getId(), temp, "newpassword1", "different1"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("don't match");

        accounts.changePassword(u.getId(), temp, "newpassword1", "newpassword1");
        assertThat(u.isMustChangePassword()).isFalse();
        assertThat(encoder.matches("newpassword1", u.getPasswordHash())).isTrue();
        mvc.perform(get("/").with(user(login))).andExpect(status().isOk());
    }

    @Test
    void adminsCantResetTheirOwnPasswordThisWay() {
        User u = newCustomer();
        assertThatThrownBy(() -> accounts.resetPassword(u.getId(), u.getId(), "admin"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void termsAndPrivacyAreOpenToEveryone() throws Exception {
        mvc.perform(get("/terms")).andExpect(status().isOk());
        mvc.perform(get("/privacy")).andExpect(status().isOk());
    }
}
