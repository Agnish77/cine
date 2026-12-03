package com.cfs.BookMyShowBE.config;

import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.repository.CustomerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
@Profile("prod")
public class ProdAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProdAdminInitializer.class);

    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;

    public ProdAdminInitializer(CustomerRepository customerRepository,
                                PasswordEncoder passwordEncoder,
                                Environment environment) {
        this.customerRepository = customerRepository;
        this.passwordEncoder = passwordEncoder;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String rawEmail = environment.getProperty("ADMIN_EMAIL");
        String rawPassword = environment.getProperty("ADMIN_PASSWORD");

        if (rawEmail == null || rawEmail.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            log.info("ADMIN_EMAIL or ADMIN_PASSWORD not set; skipping production admin bootstrap.");
            return;
        }

        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        if (customerRepository.existsByEmail(email)) {
            log.info("Production admin account already exists; skipping bootstrap.");
            return;
        }

        String phone = "0000000000";
        if (customerRepository.existsByPhone(phone)) {
            phone = "0000000001";
        }

        Customer admin = new Customer(
                "Administrator",
                email,
                phone,
                passwordEncoder.encode(rawPassword),
                "ROLE_ADMIN"
        );
        customerRepository.save(admin);
        log.info("Production admin account bootstrapped.");
    }
}
