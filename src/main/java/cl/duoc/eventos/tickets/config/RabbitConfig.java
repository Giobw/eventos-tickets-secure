package cl.duoc.eventos.tickets.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.boot.ApplicationRunner;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topología de RabbitMQ (se declara sola al conectar):
 *
 *  productor --> [tickets.exchange] --tickets.evento--> COLA 1 (tickets.cola1)
 *                                                          |  (mensaje rechazado / no procesable)
 *                                                          v
 *  productor (si falla el envío) --> [tickets.dlx] --tickets.error--> COLA 2 (tickets.cola2.errores)
 *
 * La cola 1 tiene configurado el Dead Letter Exchange (DLX) hacia la cola 2: todo mensaje que el consumidor
 * rechace (por ejemplo, si falla al guardarlo en Oracle) termina automáticamente en la cola de errores.
 */
@Configuration
public class RabbitConfig {

    public static final String EXCHANGE = "tickets.exchange";
    public static final String QUEUE_1 = "tickets.cola1";
    public static final String ROUTING_KEY_1 = "tickets.evento";

    public static final String DLX = "tickets.dlx";
    public static final String QUEUE_2 = "tickets.cola2.errores";
    public static final String ROUTING_KEY_2 = "tickets.error";

    /**
     * Declara las colas y exchanges al conectar. Se define explícitamente (con tipo RabbitAdmin) porque la
     * autoconfiguración de Spring Boot lo expone solo como AmqpAdmin y no se puede inyectar como RabbitAdmin.
     */
    @Bean
    public RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
        return new RabbitAdmin(connectionFactory);
    }

    /**
     * Abre una conexión al arrancar para que RabbitAdmin declare las colas y exchanges de inmediato.
     * Si RabbitMQ no está disponible, la app arranca igual y las declara cuando logre conectarse.
     */
    @Bean
    public ApplicationRunner declararColasAlArrancar(ConnectionFactory connectionFactory) {
        Logger log = LoggerFactory.getLogger(RabbitConfig.class);
        return args -> {
            try {
                connectionFactory.createConnection().close();
                log.info("Colas {} y {} declaradas en RabbitMQ", QUEUE_1, QUEUE_2);
            } catch (Exception e) {
                log.warn("RabbitMQ no disponible al arrancar; las colas se declararán al conectar: {}", e.getMessage());
            }
        };
    }

    @Bean
    public DirectExchange ticketsExchange() {
        return new DirectExchange(EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DLX, true, false);
    }

    /** Cola 1: mensajes de tickets pendientes de guardar en Oracle. Su DLX es la cola 2. */
    @Bean
    public Queue queue1() {
        return QueueBuilder.durable(QUEUE_1)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", ROUTING_KEY_2)
                .build();
    }

    /** Cola 2: almacena todos los mensajes con errores. */
    @Bean
    public Queue queue2() {
        return QueueBuilder.durable(QUEUE_2).build();
    }

    @Bean
    public Binding binding1() {
        return BindingBuilder.bind(queue1()).to(ticketsExchange()).with(ROUTING_KEY_1);
    }

    @Bean
    public Binding binding2() {
        return BindingBuilder.bind(queue2()).to(deadLetterExchange()).with(ROUTING_KEY_2);
    }

    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }
}
