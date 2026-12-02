package com.example.ticketreservation.service;

import com.example.ticketreservation.dto.EventRequest;
import com.example.ticketreservation.dto.EventResponse;
import com.example.ticketreservation.exception.ApiException;
import com.example.ticketreservation.model.Event;
import com.example.ticketreservation.model.ReservationStatus;
import com.example.ticketreservation.repository.EventRepository;
import com.example.ticketreservation.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class EventService {

    private final EventRepository eventRepository;
    private final ReservationRepository reservationRepository;
    private final MongoTemplate mongoTemplate;

    public List<EventResponse> getAllEvents(String nameFilter) {
        List<Event> events = (nameFilter != null && !nameFilter.isBlank())
                ? eventRepository.findByNameContainingIgnoreCase(nameFilter.trim())
                : eventRepository.findAll();

        return events.stream().map(this::toResponse).toList();
    }

    public EventResponse getEventById(String id) {
        Event event = findEventOrThrow(id);
        return toResponse(event);
    }

    public EventResponse createEvent(EventRequest request, String organizerUsername) {
        Event event = Event.builder()
                .name(request.name().trim())
                .description(request.description() != null ? request.description().trim() : "")
                .venue(request.venue().trim())
                .eventDate(request.eventDate())
                .totalSeats(request.totalSeats())
                .availableSeats(request.totalSeats())
                .ticketPrice(request.ticketPrice())
                .organizerUsername(organizerUsername)
                .build();

        return toResponse(eventRepository.save(event));
    }

    public EventResponse updateEvent(String id, EventRequest request, Authentication auth) {
        Event event = findEventOrThrow(id);
        boolean isAdmin = hasRole(auth, "ROLE_ADMIN");
        boolean isOwner = event.getOrganizerUsername().equals(auth.getName());

        if (!isAdmin && !isOwner) {
            throw new ApiException(HttpStatus.FORBIDDEN, "You can only edit your own events");
        }

        int bookedSeats = event.getTotalSeats() - event.getAvailableSeats();
        if (request.totalSeats() < bookedSeats) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Total seats cannot be less than already booked seats (" + bookedSeats + ")"
            );
        }

        event.setName(request.name().trim());
        event.setDescription(request.description() != null ? request.description().trim() : "");
        event.setVenue(request.venue().trim());
        event.setEventDate(request.eventDate());
        event.setTotalSeats(request.totalSeats());
        event.setAvailableSeats(request.totalSeats() - bookedSeats);
        event.setTicketPrice(request.ticketPrice());

        return toResponse(eventRepository.save(event));
    }

    public void deleteEvent(String id) {
        Event event = findEventOrThrow(id);
        boolean hasConfirmed = reservationRepository.existsByEventIdAndStatus(id, ReservationStatus.CONFIRMED);
        if (hasConfirmed) {
            throw new ApiException(HttpStatus.CONFLICT, "Cannot delete event with active confirmed reservations");
        }
        eventRepository.delete(event);
    }

    public Event reserveSeatsAtomically(String eventId, int seats) {
        Query query = new Query(
                Criteria.where("_id").is(eventId)
                        .and("availableSeats").gte(seats)
        );
        Update update = new Update().inc("availableSeats", -seats);
        FindAndModifyOptions options = FindAndModifyOptions.options().returnNew(true);

        Event updated = mongoTemplate.findAndModify(query, update, options, Event.class);
        if (updated == null) {
            if (!eventRepository.existsById(eventId)) {
                throw new ApiException(HttpStatus.NOT_FOUND, "Event not found");
            }
            throw new ApiException(HttpStatus.CONFLICT, "Not enough available seats");
        }
        return updated;
    }

    public void releaseSeatsAtomically(String eventId, int seats) {
        Query query = new Query(Criteria.where("_id").is(eventId));
        Update update = new Update().inc("availableSeats", seats);
        mongoTemplate.findAndModify(query, update, Event.class);
    }

    public Event findEventOrThrow(String id) {
        return eventRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Event not found with id: " + id));
    }

    private boolean hasRole(Authentication auth, String role) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(role));
    }

    public EventResponse toResponse(Event e) {
        return new EventResponse(
                e.getId(),
                e.getName(),
                e.getDescription(),
                e.getVenue(),
                e.getEventDate(),
                e.getTotalSeats(),
                e.getAvailableSeats(),
                e.getTicketPrice(),
                e.getOrganizerUsername()
        );
    }
}