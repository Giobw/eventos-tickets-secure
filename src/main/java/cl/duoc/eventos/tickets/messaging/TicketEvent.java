package cl.duoc.eventos.tickets.messaging;

import cl.duoc.eventos.tickets.model.Ticket;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Mensaje que viaja por las colas cada vez que un ticket se crea, modifica o elimina. */
public record TicketEvent(
        String messageId,
        String eventType,      // TICKET_CREADO | TICKET_MODIFICADO | TICKET_ELIMINADO
        Long ticketId,
        String code,
        String eventId,
        String eventName,
        String userId,
        String userName,
        String seat,
        BigDecimal price,
        String status,
        String s3Key,
        LocalDateTime occurredAt) {

    public static final String CREATED = "TICKET_CREADO";
    public static final String UPDATED = "TICKET_MODIFICADO";
    public static final String DELETED = "TICKET_ELIMINADO";

    public static TicketEvent of(String eventType, Ticket t) {
        return new TicketEvent(UUID.randomUUID().toString(), eventType, t.getId(), t.getCode(),
                t.getEventId(), t.getEventName(), t.getUserId(), t.getUserName(), t.getSeat(),
                t.getPrice(), t.getStatus() == null ? null : t.getStatus().name(),
                t.getS3Key(), LocalDateTime.now());
    }
}
