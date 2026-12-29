package integrationtests.listener;

import com.airline.airlinebackend.config.AppConfig;
import com.airline.airlinebackend.config.DatasourceConfig;
import com.airline.airlinebackend.dao.UserDAO;
import com.airline.airlinebackend.listener.AppContextListener;
import com.airline.airlinebackend.model.User;
import com.airline.airlinebackend.model.enums.Role;
import com.airline.airlinebackend.model.enums.UserStatus;
import com.airline.airlinebackend.security.PasswordEncoder;
import com.zaxxer.hikari.HikariDataSource;
import integrationtests.DAO.AbstractDAOIT;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.lang.reflect.Field;
import java.util.Optional;

import static integrationtests.DAO.userDao.UserTestDataBuilder.anAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.Mockito.mock;

/**
 * Integration tests for {@link AppContextListener}.
 * <p>
 * Runs against a real Postgres via Testcontainers (see {@link AbstractDAOIT})
 * with the real Flyway migrations, connection pool and Argon2 encoder — no mocks.
 * <p>
 * Admin credentials are read from {@link AppConfig} so the tests assert against
 * exactly the values the listener itself resolves.
 */
@Tag("integration")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("AppContextListener integration tests")
public class AppContextListenerIT extends AbstractDAOIT {

    /**
     * Placeholder hash seeded by V6__insert_initial_admin.sql.
     * The listener must detect and replace it with a real Argon2 hash.
     */
    private static final String MIGRATION_PLACEHOLDER_HASH =
            "$argon2id$v=19$m=65536,t=3,p=4$c29tZXNhbHRzb21lc2FsdA$hash_placeholder";

    private final AppContextListener listener = new AppContextListener();
    private final UserDAO userDao = new UserDAO();

    /**
     * contextDestroyed() closes the shared connection pool, and
     * {@link DatasourceConfig#getDataSource()} does not recover a closed pool
     * (shutdown() leaves the static field pointing at the closed instance).
     * Hence explicit ordering: the shutdown test runs last.
     */
    @Test
    @Order(1)
    @DisplayName("should create initial admin when database has none")
    void contextInitialized_noAdminInDatabase_createsInitialAdminWithConfiguredPassword() {
        // Arrange — users table is empty after cleanup

        // Act
        listener.contextInitialized(contextEvent());

        // Assert
        Optional<User> found = userDao.findByEmail(config().getInitialAdminEmail());
        assertThat(found).isPresent();

        User admin = found.get();
        assertSoftly(softly -> {
            softly.assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
            softly.assertThat(admin.getStatus()).isEqualTo(UserStatus.ACTIVE);
            softly.assertThat(admin.getName()).isEqualTo("System Administrator");
            softly.assertThat(admin.isPasswordChangeRequired()).isTrue();
            softly.assertThat(admin.isFirstLoginCompleted()).isFalse();
        });
        assertThat(PasswordEncoder.verify(config().getInitialAdminPassword(), admin.getPasswordHash()))
                .as("admin password hash must verify against the configured password")
                .isTrue();
        assertThat(userDao.countAdmins())
                .as("exactly one admin must exist after initialization")
                .isEqualTo(1);
    }

    @Test
    @Order(2)
    @DisplayName("should replace migration placeholder hash with real Argon2 hash in place")
    void contextInitialized_placeholderHashFromMigration_replacesHashInPlace() {
        // Arrange — replicate the admin row as seeded by the V6 migration
        User migrationAdmin = anAdmin()
                .withEmail(config().getInitialAdminEmail())
                .withName("System administrator")
                .withPasswordHash(MIGRATION_PLACEHOLDER_HASH)
                .withStatus(UserStatus.ACTIVE)
                .withPasswordChangeRequired(true)
                .withFirstLoginCompleted(false)
                .build();
        User saved = userDao.save(migrationAdmin);

        // Act
        listener.contextInitialized(contextEvent());

        // Assert
        Optional<User> reloaded = userDao.findByEmail(config().getInitialAdminEmail());
        assertThat(reloaded).isPresent();

        User admin = reloaded.get();
        assertSoftly(softly -> {
            softly.assertThat(admin.getId())
                    .as("placeholder admin must be updated in place, not duplicated")
                    .isEqualTo(saved.getId());
            softly.assertThat(admin.getPasswordHash())
                    .doesNotContain("hash_placeholder");
            softly.assertThat(admin.isPasswordChangeRequired()).isTrue();
        });
        assertThat(PasswordEncoder.verify(config().getInitialAdminPassword(), admin.getPasswordHash()))
                .as("replaced hash must verify against the configured password")
                .isTrue();
        assertThat(userDao.countAdmins()).isEqualTo(1);
    }

    @Test
    @Order(3)
    @DisplayName("should leave existing admin with real password hash untouched")
    void contextInitialized_adminWithRealHash_leavesExistingAdminUntouched() {
        // Arrange — admin already has a real hash of a different password
        String originalHash = PasswordEncoder.encode("SomeUnrelated@Pass1!");
        User existing = anAdmin()
                .withEmail(config().getInitialAdminEmail())
                .withPasswordHash(originalHash)
                .withStatus(UserStatus.ACTIVE)
                .withPasswordChangeRequired(false)
                .withFirstLoginCompleted(true)
                .build();
        userDao.save(existing);

        // Act
        listener.contextInitialized(contextEvent());

        // Assert
        Optional<User> reloaded = userDao.findByEmail(config().getInitialAdminEmail());
        assertThat(reloaded).isPresent();

        User admin = reloaded.get();
        assertSoftly(softly -> {
            softly.assertThat(admin.getPasswordHash())
                    .as("existing real hash must not be re-encoded")
                    .isEqualTo(originalHash);
            softly.assertThat(admin.isPasswordChangeRequired()).isFalse();
            softly.assertThat(admin.isFirstLoginCompleted()).isTrue();
        });
        assertThat(userDao.countAdmins()).isEqualTo(1);
    }

    @Test
    @Order(4)
    @DisplayName("should close connection pool on shutdown")
    void contextDestroyed_shutsDownConnectionPool() throws Exception {
        // Act + Assert — must not throw
        assertThatCode(() -> listener.contextDestroyed(contextEvent()))
                .doesNotThrowAnyException();

        Field poolField = DatasourceConfig.class.getDeclaredField("dataSource");
        poolField.setAccessible(true);

        HikariDataSource pool = (HikariDataSource) poolField.get(null);
        assertThat(pool)
                .as("the shared Hikari pool must be closed after context shutdown")
                .isNotNull();
        assertThat(pool.isClosed()).isTrue();

        // DatasourceConfig.shutdown() leaves the static field pointing at the
        // closed pool — reset it so later lifecycle steps (@AfterAll, sibling
        // IT classes) can recreate a fresh pool lazily.
        poolField.set(null, null);
    }

    private AppConfig config() {
        return AppConfig.getInstance();
    }

    private ServletContextEvent contextEvent() {
        // The listener never reads the ServletContext, but ServletContextEvent
        // requires a non-null source — a bare mock is just a non-null token,
        // not a substituted dependency
        return new ServletContextEvent(mock(ServletContext.class));
    }
}
