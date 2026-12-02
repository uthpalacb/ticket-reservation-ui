package com.example.ticketreservation.service;

import java.math.RoundingMode;
import com.example.ticketreservation.dto.ReservationRequest;
import com.example.ticketreservation.dto.ReservationResponse;
import com.example.ticketreservation.exception.ApiException;
import com.example.ticketreservation.model.Event;
import com.example.ticketreservation.model.Reservation;
import com.example.ticketreservation.model.ReservationStatus;
import com.example.ticketreservation.repository.EventRepository;
import com.example.ticketreservation.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReservationService {

    private final ReservationRepository reservationRepository;
    private final EventRepository eventRepository;
    private final EventService eventService;

    public ReservationResponse createReservation(ReservationRequest request, String customerUsername) {
        Event updatedEvent = eventService.reserveSeatsAtomically(request.eventId(), request.seats());

        BigDecimal totalAmount = updatedEvent.getTicketPrice()
                .multiply(BigDecimal.valueOf(request.seats()));

        String code = "TKT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();

        Reservation reservation = Reservation.builder()
                .reservationCode(code)
                .eventId(updatedEvent.getId())
                .eventName(updatedEvent.getName())
                .customerUsername(customerUsername)
                .seats(request.seats())
                .totalAmount(totalAmount)
                .status(ReservationStatus.CONFIRMED)
                .createdAt(LocalDateTime.now())
                .build();

        return toResponse(reservationRepository.save(reservation));
    }

    public List<ReservationResponse> getMyReservations(String customerUsername) {
        return reservationRepository.findByCustomerUsernameOrderByCreatedAtDesc(customerUsername)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public List<ReservationResponse> getReservationsForRole(Authentication auth) {
        boolean isAdmin = auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));

        if (isAdmin) {
            return reservationRepository.findAll().stream()
                    .map(this::toResponse)
                    .toList();
        }

        List<String> organizerEventIds = eventRepository.findByOrganizerUsername(auth.getName())
                .stream()
                .map(Event::getId)
                .toList();

        if (organizerEventIds.isEmpty()) {
            return List.of();
        }

        return reservationRepository.findByEventIdIn(organizerEventIds).stream()
                .map(this::toResponse)
                .toList();
    }

    public ReservationResponse cancelReservation(String reservationId, Authentication auth) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Reservation not found"));

        boolean isAdmin = auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        boolean isOwner = reservation.getCustomerUsername().equals(auth.getName());

        if (!isAdmin && !isOwner) {
            throw new ApiException(HttpStatus.FORBIDDEN, "You can only cancel your own reservations");
        }

        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            reservation.setStatus(ReservationStatus.CANCELLED);
            eventService.releaseSeatsAtomically(reservation.getEventId(), reservation.getSeats());
            reservationRepository.save(reservation);
        }

        return toResponse(reservation);
    }

    public ReservationResponse update(String reservationId, int seats, Authentication auth) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Reservation not found"));

        boolean isAdmin = auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        if (!isAdmin && !reservation.getCustomerUsername().equals(auth.getName())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "You can only change your own reservations");
        }
        if (reservation.getStatus() != ReservationStatus.CONFIRMED) {
            throw new ApiException(HttpStatus.CONFLICT, "A cancelled reservation cannot be changed");
        }

        // keep the price per seat that applied when the booking was made
        BigDecimal unitPrice = reservation.getTotalAmount()
                .divide(BigDecimal.valueOf(reservation.getSeats()), 2, RoundingMode.HALF_UP);

        int difference = seats - reservation.getSeats();
        if (difference > 0) {
            eventService.reserveSeatsAtomically(reservation.getEventId(), difference);
        } else if (difference < 0) {
            eventService.releaseSeatsAtomically(reservation.getEventId(), -difference);
        }

        reservation.setSeats(seats);
        reservation.setTotalAmount(unitPrice.multiply(BigDecimal.valueOf(seats)));
        return toResponse(reservationRepository.save(reservation));
    }

    public ReservationResponse toResponse(Reservation r) {
        return new ReservationResponse(
                r.getId(),
                r.getReservationCode(),
                r.getEventId(),
                r.getEventName(),
                r.getCustomerUsername(),
                r.getSeats(),
                r.getTotalAmount(),
                r.getStatus(),
                r.getCreatedAt()
        );
    }
}