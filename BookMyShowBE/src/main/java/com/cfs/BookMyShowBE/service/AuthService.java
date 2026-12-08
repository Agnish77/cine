package com.cfs.BookMyShowBE.service;

import com.cfs.BookMyShowBE.dto.AuthRequest;
import com.cfs.BookMyShowBE.dto.AuthResponse;
import com.cfs.BookMyShowBE.dto.RegisterRequest;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.repository.CustomerRepository;
import com.cfs.BookMyShowBE.security.JwtService;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class AuthService {

    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    public AuthService(CustomerRepository customerRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       AuthenticationManager authenticationManager) {
        this.customerRepository = customerRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.authenticationManager = authenticationManager;
    }

    public AuthResponse register(RegisterRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String phone = request.phone().trim();

        if (customerRepository.existsByEmail(email)) {
            throw new IllegalStateException("An account already exists with this email");
        }
        if (customerRepository.existsByPhone(phone)) {
            throw new IllegalStateException("An account already exists with this phone number");
        }

        // Explicitly force ROLE_CUSTOMER for all self-service registrations.
        // Any role field provided in the request body is intentionally ignored.
        Customer customer = new Customer(
                request.name().trim(),
                email,
                phone,
                passwordEncoder.encode(request.password()),
                "ROLE_CUSTOMER"
        );
        Customer saved = customerRepository.save(customer);

        String token = jwtService.generateToken(saved);
        return new AuthResponse(token, saved.getId(), saved.getName(), saved.getEmail(), saved.getRole());
    }

    public AuthResponse login(AuthRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);

        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, request.password())
        );

        Customer customer = customerRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("No profile found with email: " + email));

        String token = jwtService.generateToken(customer);
        return new AuthResponse(token, customer.getId(), customer.getName(), customer.getEmail(), customer.getRole());
    }
}
