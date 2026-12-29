package com.airline.airlinebackend.listener;

import com.airline.airlinebackend.config.AppConfig;
import com.airline.airlinebackend.config.DatasourceConfig;
import com.airline.airlinebackend.dao.UserDAO;
import com.airline.airlinebackend.model.User;
import com.airline.airlinebackend.model.enums.Role;
import com.airline.airlinebackend.model.enums.UserStatus;
import com.airline.airlinebackend.security.PasswordEncoder;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;


/**
 * Application context listener for initialization and cleanup
 */
@WebListener
public class AppContextListener implements ServletContextListener {

    private static final Logger logger = LoggerFactory.getLogger(AppContextListener.class);

    @Override
    public void contextInitialized(ServletContextEvent sce) {
        logger.info("Initializing Airline Staff Application...");

        try {
            // Load configuration
            AppConfig config = AppConfig.getInstance();
            logger.info("Configuration loaded successfully");

            // Run database migrations
            DatasourceConfig.runMigration();
            logger.info("Database migrations completed");

            // Initialize connection pool
            DatasourceConfig.getDataSource();
            logger.info("Database connection pool initialized");

            // Initialize or update initial admin
            initializeAdmin(config);

            logger.info("Airline Staff Application initialized successfully");

        } catch (Exception e) {
            logger.error("Failed to initialize application", e);
            throw new RuntimeException("Application initialization failed", e);
        }
    }

    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        logger.info("Shutting down Airline Staff Application...");

        DatasourceConfig.shutdown();

        logger.info("Airline Staff Application shut down successfully");
    }

    private void initializeAdmin(AppConfig config) {
        UserDAO userDao = new UserDAO();

        Optional<User> existingAdmin = userDao.findByEmail(config.getInitialAdminEmail());

        if (existingAdmin.isEmpty()) {
            // Create initial admin
            logger.info("Creating initial admin user: {}", config.getInitialAdminEmail());

            User admin = User.builder()
                    .email(config.getInitialAdminEmail())
                    .passwordHash(PasswordEncoder.encode(config.getInitialAdminPassword()))
                    .name("System Administrator")
                    .role(Role.ADMIN)
                    .status(UserStatus.ACTIVE)
                    .passwordChangeRequired(true)
                    .firstLoginCompleted(false)
                    .build();

            userDao.save(admin);
            logger.info("Initial admin created successfully");

        } else {
            User admin = existingAdmin.get();

            // Check if password hash is the placeholder from migration
            if (admin.getPasswordHash().contains("hash_placeholder")) {
                logger.info("Updating initial admin password hash");

                logger.info("admin email: {}", admin.getEmail());

                String newHash = PasswordEncoder.encode(config.getInitialAdminPassword());
                userDao.update_password(admin.getId(), newHash, true);

                logger.info("Initial admin password hash updated");
            }
        }
    }
}