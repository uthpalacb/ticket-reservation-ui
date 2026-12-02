package com.example.ticketreservation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Body of PUT /api/reservations/{id}. */
public record ReservationUpdateRequest(
        @Min(value = 1, message = "At least 1 seat must be reserved")
        @Max(value = 10, message = "Cannot reserve more than 10 seats at once") int seats
) {}
