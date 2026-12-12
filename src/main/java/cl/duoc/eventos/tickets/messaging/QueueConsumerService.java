package cl.duoc.eventos.tickets.messaging;

import cl.duoc.eventos.tickets.config.RabbitConfig;
import cl.duoc.eventos.tickets.dto.QueueDtos.ConsumeResult;
import cl.duoc.eventos.tickets.dto.QueueDtos.ErrorMessage;
import cl.duoc.eventos.tickets.dto.QueueDtos.ErrorMessages;
import cl.duoc.eventos.tickets.dto.QueueDtos.QueueStatus;
import cl.duoc.eventos.tickets.model.TicketMensaje;
import cl.duoc.eventos.tickets.repository.TicketMensajeRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.GetResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Consumidor de la cola 1. Se ejecuta bajo demanda (endpoint POST /api/queue/consume): retira mensajes de la
 * cola 1 y los guarda en Oracle Cloud (tabla TICKET_MENSAJES_COLA).
 *  - Guardado correcto  -> basicAck (el mensaje sale de la cola).
 *  - Mensaje duplicado   -> basicAck (ya estaba guardado, es idempotente).
 *  - Error al procesar   -> basicNack sin reencolar: RabbitMQ lo envía a la cola 2 por el Dead Letter Exchange.
 */
@Service
public class QueueConsumerService {

    private static final Logger log = LoggerFactory.getLogger(QueueConsumerService.class);

    private final RabbitTemplate rabbit;
    private final RabbitAdmin admin;
    private final TicketMensajeRepository repository;
    private final ObjectMapper mapper;

    public QueueConsumerService(RabbitTemplate rabbit, RabbitAdmin admin,
                                TicketMensajeRepository repository, ObjectMapper mapper) {
        this.rabbit = rabbit;
        this.admin = admin;
        this.repository = repository;
        this.mapper = mapper;
    }

    public ConsumeResult consume(int max) {
        int[] counters = new int[4]; // 0 consumidos, 1 guardados, 2 duplicados, 3 a cola de errores
        rabbit.execute(channel -> {
            for (int i = 0; i < max; i++) {
                GetResponse response = channel.basicGet(RabbitConfig.QUEUE_1, false);
                if (response == null) {
                    break; // cola vacía
                }
                counters[0]++;
                long tag = response.getEnvelope().getDeliveryTag();
                try {
                    TicketEvent event = mapper.readValue(response.getBody(), TicketEvent.class);
                    if (repository.existsByMessageId(event.messageId())) {
                        counters[2]++;
                    } else {
                        repository.save(toEntity(event, new String(response.getBody(), StandardCharsets.UTF_8)));
                        counters[1]++;
                    }
                    channel.basicAck(tag, false);
                } catch (Exception e) {
                    log.warn("Mensaje rechazado, pasa a la cola 2: {}", e.getMessage());
                    counters[3]++;
                    channel.basicNack(tag, false, false); // sin reencolar -> DLX -> cola 2
                }
            }
            return null;
        });
        QueueStatus status = status();
        return new ConsumeResult(max, counters[0], counters[1], counters[2], counters[3],
                status.messagesInQueue1(), status.messagesInQueue2());
    }

    public QueueStatus status() {
        return new QueueStatus(RabbitConfig.QUEUE_1, count(RabbitConfig.QUEUE_1),
                RabbitConfig.QUEUE_2, count(RabbitConfig.QUEUE_2));
    }

    /** Muestra los mensajes de la cola 2 sin retirarlos (se devuelven a la cola). */
    public ErrorMessages peekErrors(int max) {
        List<ErrorMessage> messages = new ArrayList<>();
        rabbit.execute(channel -> {
            long lastTag = -1;
            for (int i = 0; i < max; i++) {
                GetResponse response = channel.basicGet(RabbitConfig.QUEUE_2, false);
                if (response == null) {
                    break;
                }
                lastTag = response.getEnvelope().getDeliveryTag();
                Map<String, Object> headers = new LinkedHashMap<>();
                if (response.getProps().getHeaders() != null) {
                    response.getProps().getHeaders().forEach((k, v) -> {
                        // "x-death" es una estructura interna de RabbitMQ; se resume como texto
                        headers.put(k, v == null ? null : String.valueOf(v));
                    });
                }
                messages.add(new ErrorMessage(new String(response.getBody(), StandardCharsets.UTF_8),
                        text(headers.get("x-error-reason"), "rechazado por el consumidor (dead letter)"),
                        text(headers.get("x-failed-at"), null),
                        text(headers.get("x-original-queue"), RabbitConfig.QUEUE_1),
                        headers));
            }
            if (lastTag >= 0) {
                channel.basicNack(lastTag, true, true); // devuelve todos a la cola
            }
            return null;
        });
        return new ErrorMessages(count(RabbitConfig.QUEUE_2), messages);
    }

    private TicketMensaje toEntity(TicketEvent e, String payload) {
        return new TicketMensaje(e.messageId(), e.eventType(), e.ticketId(), e.eventId(), e.userId(),
                payload.length() > 4000 ? payload.substring(0, 4000) : payload, e.occurredAt());
    }

    private long count(String queue) {
        QueueInformation info = admin.getQueueInfo(queue);
        return info == null ? 0 : info.getMessageCount();
    }

    private static String text(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }
}
