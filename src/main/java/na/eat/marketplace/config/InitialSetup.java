package na.eat.marketplace.config;

import na.eat.marketplace.domain.Category;
import na.eat.marketplace.domain.Role;
import na.eat.marketplace.domain.User;
import na.eat.marketplace.repo.CategoryRepository;
import na.eat.marketplace.repo.UserRepository;
import na.eat.marketplace.service.Slugs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a live site needs on an empty database, where demo data is off: the food categories and the
 * first admin. The admin comes from EATNA_ADMIN_EMAIL and EATNA_ADMIN_PASSWORD, so no password is
 * kept in git. Runs after DemoDataSeeder, and does nothing once categories and an admin exist.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class InitialSetup implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InitialSetup.class);

    private static final String[][] CATEGORIES = {
            {"Traditional", "🍲"}, {"Kapana & braai", "🍖"}, {"Vetkoek & fat cakes", "🥯"}, {"Lunch meals", "🍱"},
            {"Fish & seafood", "🐟"}, {"Bakery & sweets", "🥐"}, {"Vegetarian", "🥗"}, {"Drinks", "🥤"}};

    private final UserRepository users;
    private final CategoryRepository categories;
    private final PasswordEncoder encoder;
    private final String adminEmail;
    private final String adminPassword;

    public InitialSetup(UserRepository users, CategoryRepository categories, PasswordEncoder encoder,
                        @Value("${eatna.admin.email:}") String adminEmail,
                        @Value("${eatna.admin.password:}") String adminPassword) {
        this.users = users;
        this.categories = categories;
        this.encoder = encoder;
        this.adminEmail = adminEmail.trim();
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (categories.count() == 0) {
            for (int i = 0; i < CATEGORIES.length; i++) {
                Category c = new Category();
                c.setName(CATEGORIES[i][0]);
                c.setSlug(Slugs.of(CATEGORIES[i][0]));
                c.setIcon(CATEGORIES[i][1]);
                c.setSortOrder(i + 1);
                categories.save(c);
            }
            log.info("Created the {} default food categories", CATEGORIES.length);
        }

        if (users.countByRole(Role.ADMIN) > 0) return;
        if (adminEmail.isEmpty() || adminPassword.length() < 10) {
            log.warn("No admin account yet. Set EATNA_ADMIN_EMAIL and EATNA_ADMIN_PASSWORD (at least 10 characters) and restart.");
            return;
        }
        if (users.existsByEmailIgnoreCase(adminEmail)) {
            log.warn("Can't create the admin: {} is already used by another account.", adminEmail);
            return;
        }
        User admin = new User();
        admin.setName("Eat.na Admin");
        admin.setEmail(adminEmail);
        admin.setPasswordHash(encoder.encode(adminPassword));
        admin.setRole(Role.ADMIN);
        users.save(admin);
        log.info("Created admin account {}", adminEmail);
    }
}
