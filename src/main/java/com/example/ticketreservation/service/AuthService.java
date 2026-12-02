package com.example.ticketreservation.service;

import com.example.ticketreservation.dto.UserUpdateRequest;
import com.example.ticketreservation.model.ReservationStatus;
import com.example.ticketreservation.repository.ReservationRepository;
import com.example.ticketreservation.dto.AuthResponse;
import com.example.ticketreservation.dto.LoginRequest;
import com.example.ticketreservation.dto.RegisterRequest;
import com.example.ticketreservation.dto.UserResponse;
import com.example.ticketreservation.exception.ApiException;
import com.example.ticketreservation.model.AppUser;
import com.example.ticketreservation.model.Role;
import com.example.ticketreservation.repository.UserRepository;
import com.example.ticketreservation.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final ReservationRepository reservationRepository;

    public UserResponse register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.username())) {
            throw new ApiException(HttpStatus.CONFLICT, "Username already exists");
        }

        Role requestedRole = request.role() != null ? request.role() : Role.CUSTOMER;

        if (requestedRole != Role.CUSTOMER && !isCurrentUserAdmin()) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "Only an ADMIN can create ADMIN or ORGANIZER accounts"
            );
        }

        AppUser user = AppUser.builder()
                .username(request.username().trim())
                .password(passwordEncoder.encode(request.password()))
                .fullName(request.fullName().trim())
                .role(requestedRole)
                .build();

        AppUser saved = userRepository.save(user);
        return toUserResponse(saved);
    }

    public AuthResponse login(LoginRequest request) {
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.username(), request.password())
        );

        AppUser user = userRepository.findByUsername(request.username())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));

        String token = jwtService.generateToken(user.getUsername(), user.getRole().name());

        return new AuthResponse(
                token,
                "Bearer",
                jwtService.getExpirationMs(),
                user.getUsername(),
                user.getFullName(),
                user.getRole().name()
        );
    }

    public UserResponse getCurrentUser(String username) {
        AppUser user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
        return toUserResponse(user);
    }

    public List<UserResponse> getAllUsers() {
        return userRepository.findAll().stream()
                .map(this::toUserResponse)
                .toList();
    }

    public UserResponse updateUser(String id, UserUpdateRequest request, String currentUsername) {
        AppUser user = findUserOrThrow(id);
        if (user.getUsername().equals(currentUsername) && request.role() != user.getRole()) {
            throw new ApiException(HttpStatus.CONFLICT, "You cannot change your own role");
        }
        user.setFullName(request.fullName().trim());
        user.setRole(request.role());
        if (request.password() != null) {
            user.setPassword(passwordEncoder.encode(request.password()));
        }
        return toUserResponse(userRepository.save(user));
    }

    public void deleteUser(String id, String currentUsername) {
        AppUser user = findUserOrThrow(id);
        if (user.getUsername().equals(currentUsername)) {
            throw new ApiException(HttpStatus.CONFLICT, "You cannot delete your own account");
        }
        if (reservationRepository.existsByCustomerUsernameAndStatus(user.getUsername(), ReservationStatus.CONFIRMED)) {
            throw new ApiException(HttpStatus.CONFLICT, "Cannot delete a user with confirmed reservations");
        }
        userRepository.delete(user);
    }

    private AppUser findUserOrThrow(String id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private boolean isCurrentUserAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return false;
        }
        return auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    }

    public UserResponse toUserResponse(AppUser user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getFullName(),
                user.getRole().name()
        );
    }
}