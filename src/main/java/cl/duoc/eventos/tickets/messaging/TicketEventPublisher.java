package cl.duoc.eventos.tickets.messaging;

import cl.duoc.eventos.tickets.config.RabbitConfig;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;

/**
 * Productor de mensajes. Envía cada evento de ticket a la COLA 1; si el envío falla, lo envía a la COLA 2
 * (cola de errores) junto con el motivo. Un fallo de mensajería nunca tumba la operación del ticket.
 */
@Component
public class TicketEventPublisher {

    public static final String SIMULATE_HEADER = "X-Simulate-Queue-Failure";
    public static final String RESULT_HEADER = "X-Queue-Result";

    /** Dónde terminó el mensaje. */
    public enum Result { COLA_1, COLA_2, NINGUNA }

    private static final Logger log = LoggerFactory.getLogger(TicketEventPublisher.class);

    private final RabbitTemplate rabbit;
    private final long confirmTimeoutMs;
    private final boolean allowSimulation;

    public TicketEventPublisher(RabbitTemplate rabbit,
                                @Value("${app.queue.confirm-timeout-ms:5000}") long confirmTimeoutMs,
                                @Value("${app.queue.allow-failure-simulation:true}") boolean allowSimulation) {
        this.rabbit = rabbit;
        this.confirmTimeoutMs = confirmTimeoutMs;
        this.allowSimulation = allowSimulation;
    }

    /** Publica cuando la transacción de base de datos ya fue confirmada (o de inmediato si no hay transacción). */
    public void publishAfterCommit(TicketEvent event) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publish(event);
                }
            });
        } else {
            publish(event);
        }
    }

    public Result publish(TicketEvent event) {
        boolean simulate = simulationRequested();
        Result result;
        try {
            // La demostración del fallo envía a un exchange inexistente: RabbitMQ cierra el canal y se activa el plan B.
            String exchange = simulate ? "exchange.inexistente" : RabbitConfig.EXCHANGE;
            send(exchange, RabbitConfig.ROUTING_KEY_1, event, null);
            result = Result.COLA_1;
            log.info("Mensaje {} ({}) enviado a la cola 1", event.messageId(), event.eventType());
        } catch (Exception primary) {
            log.warn("No se pudo enviar el mensaje {} a la cola 1: {}. Se envía a la cola 2.",
                    event.messageId(), primary.getMessage());
            result = sendToErrorQueue(event, primary);
        }
        exposeResult(result);
        return result;
    }

    private Result sendToErrorQueue(TicketEvent event, Exception cause) {
        try {
            String reason = cause.getClass().getSimpleName() + ": " + String.valueOf(cause.getMessage());
            send(RabbitConfig.DLX, RabbitConfig.ROUTING_KEY_2, event, reason);
            return Result.COLA_2;
        } catch (Exception secondary) {
            log.error("No se pudo enviar el mensaje {} ni a la cola 1 ni a la cola 2: {}",
                    event.messageId(), secondary.getMessage());
            return Result.NINGUNA;
        }
    }

    private void send(String exchange, String routingKey, TicketEvent event, String errorReason) {
        rabbit.invoke(ops -> {
            ops.convertAndSend(exchange, routingKey, event, message -> {
                if (errorReason != null) {
                    message.getMessageProperties().setHeader("x-error-reason", truncate(errorReason));
                    message.getMessageProperties().setHeader("x-failed-at", LocalDateTime.now().toString());
                    message.getMessageProperties().setHeader("x-original-queue", RabbitConfig.QUEUE_1);
                }
                return message;
            });
            ops.waitForConfirmsOrDie(confirmTimeoutMs);
            return null;
        });
    }

    private static String truncate(String text) {
        return text.length() > 300 ? text.substring(0, 300) : text;
    }

    private boolean simulationRequested() {
        if (!allowSimulation) {
            return false;
        }
        HttpServletRequest request = currentRequest();
        return request != null && "true".equalsIgnoreCase(request.getHeader(SIMULATE_HEADER));
    }

    /** Deja en la respuesta HTTP la cola donde quedó el mensaje (útil para las pruebas en Postman). */
    private void exposeResult(Result result) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes sra) {
            HttpServletResponse response = sra.getResponse();
            if (response != null && !response.isCommitted()) {
                response.setHeader(RESULT_HEADER, result.name());
            }
        }
    }

    private static HttpServletRequest currentRequest() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes sra ? sra.getRequest() : null;
    }
}
