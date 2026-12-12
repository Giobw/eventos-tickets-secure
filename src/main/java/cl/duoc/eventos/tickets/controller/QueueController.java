package cl.duoc.eventos.tickets.controller;

import cl.duoc.eventos.tickets.dto.QueueDtos.ConsumeResult;
import cl.duoc.eventos.tickets.dto.QueueDtos.ErrorMessages;
import cl.duoc.eventos.tickets.dto.QueueDtos.QueueStatus;
import cl.duoc.eventos.tickets.dto.QueueDtos.SavedMessage;
import cl.duoc.eventos.tickets.messaging.QueueConsumerService;
import cl.duoc.eventos.tickets.repository.TicketMensajeRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Endpoints de administración de las colas (rol GESTOR). */
@RestController
@RequestMapping("/api/queue")
public class QueueController {

    private final QueueConsumerService consumer;
    private final TicketMensajeRepository repository;

    public QueueController(QueueConsumerService consumer, TicketMensajeRepository repository) {
        this.consumer = consumer;
        this.repository = repository;
    }

    /** Consume mensajes de la cola 1 y los guarda en Oracle Cloud (tabla TICKET_MENSAJES_COLA). */
    @PostMapping("/consume")
    public ConsumeResult consume(@RequestParam(defaultValue = "10") int max) {
        return consumer.consume(Math.max(1, Math.min(max, 100)));
    }

    /** Cantidad de mensajes en la cola 1 y en la cola 2 (errores). */
    @GetMapping("/status")
    public QueueStatus status() {
        return consumer.status();
    }

    /** Mensajes con error almacenados en la cola 2 (no los retira). */
    @GetMapping("/errors")
    public ErrorMessages errors(@RequestParam(defaultValue = "10") int max) {
        return consumer.peekErrors(Math.max(1, Math.min(max, 100)));
    }

    /** Últimos mensajes guardados en Oracle. */
    @GetMapping("/saved")
    public List<SavedMessage> saved() {
        return repository.findTop50ByOrderByIdDesc().stream().map(SavedMessage::from).toList();
    }
}
