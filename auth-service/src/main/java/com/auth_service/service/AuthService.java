package com.auth_service.service;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.auth_service.exception.DuplicateUserException;
import com.auth_service.login.ChangePasswordRequest;
import com.auth_service.login.RegisterRequest;
import com.auth_service.model.Role;
import com.auth_service.model.User;
import com.auth_service.repository.UserRepository;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthUserCacheService authUserCacheService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthUserCacheService authUserCacheService) {

        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authUserCacheService = authUserCacheService;
    }

    @Transactional
    public User registerUser(RegisterRequest request) {

        String email = request.getEmail().trim().toLowerCase();
        String mobile = request.getMobile().trim();

        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new DuplicateUserException(
                    "Email is already registered");
        }

        if (userRepository.existsByMobile(mobile)) {
            throw new DuplicateUserException(
                    "Mobile number is already registered");
        }

        User user = new User();

        user.setName(request.getName().trim());
        user.setEmail(email);
        user.setMobile(mobile);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRole(Role.CUSTOMER);

        String address = request.getAddress();

        user.setAddress(
                address == null || address.isBlank()
                        ? null
                        : address.trim());

        return userRepository.save(user);
    }

    public User authenticate(String username, String password) {

        String loginId = username.trim();

        User user;

        if (loginId.contains("@")) {
            user = authUserCacheService.findUserByEmail(loginId);
        } else {
            user = authUserCacheService.findUserByMobile(loginId);
        }

        if (user == null || user.getRole() != com.auth_service.model.Role.CUSTOMER) {
            return null;
        }

        if (!passwordEncoder.matches(password, user.getPassword())) {
            return null;
        }

        return user;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "authUsersByEmail", allEntries = true),
            @CacheEvict(value = "authUsersByMobile", allEntries = true)
    })
    public void changePassword(
            String email,
            ChangePasswordRequest request) {

        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Authenticated user is required");
        }

        String normalizedEmail = email.trim().toLowerCase();

        User user = userRepository
                .findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "User account not found"));

        if (!passwordEncoder.matches(
                request.currentPassword(),
                user.getPassword())) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Current password is incorrect");
        }

        if (passwordEncoder.matches(
                request.newPassword(),
                user.getPassword())) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "New password must be different from your current password");
        }

        user.setPassword(
                passwordEncoder.encode(request.newPassword()));

        userRepository.save(user);
    }
}
