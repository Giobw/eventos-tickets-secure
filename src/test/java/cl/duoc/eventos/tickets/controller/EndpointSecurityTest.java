package cl.duoc.eventos.tickets.controller;

import cl.duoc.eventos.tickets.dto.QueueDtos.QueueStatus;
import cl.duoc.eventos.tickets.messaging.QueueConsumerService;
import cl.duoc.eventos.tickets.service.TicketService;
import cl.duoc.eventos.tickets.service.TicketService.FilePayload;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifica la autorización por rol de todos los endpoints (sin base de datos real ni RabbitMQ). */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:sectest", "S3_BUCKET=test"})
@AutoConfigureMockMvc
class EndpointSecurityTest {

    @Autowired
    MockMvc mvc;

    @MockBean
    TicketService ticketService;

    @MockBean
    QueueConsumerService queueService;

    private static org.springframework.test.web.servlet.request.RequestPostProcessor role(String role) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Test
    void sinTokenTodoEndpointDevuelve401() throws Exception {
        mvc.perform(get("/api/tickets/1/download")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/queue/status")).andExpect(status().isUnauthorized());
    }

    @Test
    void rolDescargaPuedeDescargarTickets() throws Exception {
        when(ticketService.download(anyLong())).thenReturn(new FilePayload("ticket00001.pdf", new byte[]{1}));
        mvc.perform(get("/api/tickets/1/download").with(role("DESCARGA"))).andExpect(status().isOk());
    }

    @Test
    void rolDescargaNoPuedeUsarElRestoDeEndpoints() throws Exception {
        mvc.perform(get("/api/tickets").with(role("DESCARGA"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/tickets/1").with(role("DESCARGA"))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/tickets/1").with(role("DESCARGA"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/queue/status").with(role("DESCARGA"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/events/E1/stats").with(role("DESCARGA"))).andExpect(status().isForbidden());
    }

    @Test
    void rolGestorUsaElRestoDeEndpointsPeroNoLaDescarga() throws Exception {
        when(queueService.status()).thenReturn(new QueueStatus("q1", 0, "q2", 0));
        mvc.perform(get("/api/queue/status").with(role("GESTOR"))).andExpect(status().isOk());
        mvc.perform(get("/api/tickets").with(role("GESTOR"))).andExpect(status().isOk());
        mvc.perform(get("/api/tickets/1/download").with(role("GESTOR"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/tickets/event/E1/download").with(role("GESTOR"))).andExpect(status().isForbidden());
    }

    @Test
    void tokenSinRolEsRechazado() throws Exception {
        mvc.perform(get("/api/tickets").with(jwt())).andExpect(status().isForbidden());
    }

    @Test
    void healthEsPublico() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
