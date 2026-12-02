package com.example.ticketreservation.config;

import com.example.ticketreservation.model.AppUser;
import com.example.ticketreservation.model.Event;
import com.example.ticketreservation.model.Role;
import com.example.ticketreservation.repository.EventRepository;
import com.example.ticketreservation.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
public class DataLoader implements CommandLineRunner {

    private final UserRepository userRepository;
    private final EventRepository eventRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) {
        createUserIfMissing("admin", "admin123", "System Administrator", Role.ADMIN);
        createUserIfMissing("organizer", "organizer123", "Event Organizer", Role.ORGANIZER);
        createUserIfMissing("customer", "customer123", "Sample Customer", Role.CUSTOMER);

        if (eventRepository.count() == 0) {
            Event sampleEvent = Event.builder()
                    .name("Kelaniya Music Night")
                    .description("Annual live concert")
                    .venue("BMICH Colombo")
                    .eventDate(LocalDateTime.of(2030, 12, 15, 19, 0))
                    .totalSeats(50)
                    .availableSeats(50)
                    .ticketPrice(BigDecimal.valueOf(1500))
                    .organizerUsername("organizer")
                    .build();

            eventRepository.saveAll(List.of(sampleEvent));
        }
    }

    private void createUserIfMissing(String username, String rawPassword, String fullName, Role role) {
        if (!userRepository.existsByUsername(username)) {
            AppUser user = AppUser.builder()
                    .username(username)
                    .password(passwordEncoder.encode(rawPassword))
                    .fullName(fullName)
                    .role(role)
                    .build();
            userRepository.save(user);
        }
    }
}