package cl.duoc.eventos.tickets;

import cl.duoc.eventos.tickets.messaging.QueueConsumerService;
import cl.duoc.eventos.tickets.messaging.TicketEventPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Arranca el contexto completo (sin broker real) para detectar errores de cableado de beans. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:wiring", "S3_BUCKET=test"})
class ContextWiringTest {

    @Autowired
    QueueConsumerService consumer;

    @Autowired
    TicketEventPublisher publisher;

    @Autowired
    RabbitAdmin admin;

    @Test
    void elContextoArrancaConProductorConsumidorYAdmin() {
        assertNotNull(consumer);
        assertNotNull(publisher);
        assertNotNull(admin);
    }
}
