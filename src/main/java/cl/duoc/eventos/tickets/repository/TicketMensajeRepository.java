package cl.duoc.eventos.tickets.repository;

import cl.duoc.eventos.tickets.model.TicketMensaje;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TicketMensajeRepository extends JpaRepository<TicketMensaje, Long> {

    boolean existsByMessageId(String messageId);

    List<TicketMensaje> findTop50ByOrderByIdDesc();
}
