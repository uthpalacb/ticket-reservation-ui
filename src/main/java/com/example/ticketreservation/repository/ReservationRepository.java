package com.example.ticketreservation.repository;

import com.example.ticketreservation.model.Reservation;
import com.example.ticketreservation.model.ReservationStatus;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ReservationRepository extends MongoRepository<Reservation, String> {
    List<Reservation> findByCustomerUsernameOrderByCreatedAtDesc(String customerUsername);
    List<Reservation> findByEventIdIn(List<String> eventIds);
    boolean existsByCustomerUsernameAndStatus(String customerUsername, ReservationStatus status);
    boolean existsByEventIdAndStatus(String eventId, ReservationStatus status);
}