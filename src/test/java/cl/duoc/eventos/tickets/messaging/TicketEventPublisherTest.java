package cl.duoc.eventos.tickets.messaging;

import cl.duoc.eventos.tickets.config.RabbitConfig;
import cl.duoc.eventos.tickets.messaging.TicketEventPublisher.Result;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TicketEventPublisherTest {

    private final TicketEvent event = new TicketEvent("m1", TicketEvent.CREATED, 1L, "c", "E1", "Concierto",
            "U1", "Ana", "A1", BigDecimal.TEN, "RESERVADO", "E1/U1/ticket00001.pdf", LocalDateTime.now());

    /** Plantilla que registra el exchange usado y falla si el exchange es el de la cola 1. */
    private RabbitTemplate template(AtomicReference<String> lastExchange, boolean failQueue1, boolean failQueue2) {
        RabbitTemplate template = mock(RabbitTemplate.class);
        when(template.invoke(any())).thenAnswer(inv -> {
            RabbitOperations ops = mock(RabbitOperations.class);
            org.mockito.Mockito.doAnswer(a -> {
                lastExchange.set(a.getArgument(0));
                boolean toQueue1 = RabbitConfig.EXCHANGE.equals(a.getArgument(0));
                if ((toQueue1 && failQueue1) || (!toQueue1 && failQueue2)) {
                    throw new AmqpConnectException(new RuntimeException("broker caído"));
                }
                return null;
            }).when(ops).convertAndSend(any(String.class), any(String.class), any(Object.class),
                    any(org.springframework.amqp.core.MessagePostProcessor.class));
            return ((RabbitOperations.OperationsCallback<?>) inv.getArgument(0)).doInRabbit(ops);
        });
        return template;
    }

    @Test
    void enviaALaCola1CuandoTodoFunciona() {
        var exchange = new AtomicReference<String>();
        var publisher = new TicketEventPublisher(template(exchange, false, false), 1000, true);

        assertEquals(Result.COLA_1, publisher.publish(event));
        assertEquals(RabbitConfig.EXCHANGE, exchange.get());
    }

    @Test
    void siFallaLaCola1EnviaALaCola2() {
        var exchange = new AtomicReference<String>();
        var publisher = new TicketEventPublisher(template(exchange, true, false), 1000, true);

        assertEquals(Result.COLA_2, publisher.publish(event));
        assertEquals(RabbitConfig.DLX, exchange.get());
    }

    @Test
    void siFallanAmbasColasNoLanzaExcepcion() {
        var exchange = new AtomicReference<String>();
        var publisher = new TicketEventPublisher(template(exchange, true, true), 1000, true);

        assertEquals(Result.NINGUNA, publisher.publish(event));
    }
}
