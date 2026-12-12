# Sistema de Gestión de Reservas de Eventos con Tickets — Exp. 3 (colas asíncronas)

CDY2204 Desarrollo Cloud Native · Giovanni Bencini

Microservicio Spring Boot (Java 17) que genera tickets en PDF (EFS + S3), securitizado con Spring Security + Azure AD
(Entra ID), publicado tras AWS API Gateway, y ahora **asíncrono con RabbitMQ**.

## Arquitectura de colas
```
POST/PUT/DELETE ticket ──► productor ──► tickets.exchange ──► COLA 1  tickets.cola1
                              │ (falla el envío)                 │  POST /api/queue/consume
                              ▼                                  ▼  (consumidor)
                          tickets.dlx ──────────────► COLA 2  tickets.cola2.errores      Oracle Cloud
                                                       ▲        (tabla TICKET_MENSAJES_COLA)
                                 mensaje rechazado ────┘  (Dead Letter Exchange de la cola 1)
```
* **Productor** (`TicketEventPublisher`): envía cada evento (creado/modificado/eliminado) a la cola 1 con confirmación del
  broker. Si falla, lo envía a la cola 2 con `x-error-reason`. La operación del ticket nunca se cae por la mensajería.
* **Consumidor** (`QueueConsumerService`, endpoint `POST /api/queue/consume`): retira mensajes de la cola 1 y los guarda en
  la base relacional en la nube (Amazon RDS PostgreSQL; también compatible con Oracle Cloud) en la tabla **TICKET_MENSAJES_COLA** (distinta de `TICKETS`). Si no puede procesar un mensaje lo rechaza y
  RabbitMQ lo deriva a la cola 2 (DLX).
* RabbitMQ corre en un contenedor Docker (`rabbitmq:3-management`). Panel: puerto 15672.
* Demostración del fallo: cabecera `X-Simulate-Queue-Failure: true` en la creación (la respuesta trae `X-Queue-Result`).

## Roles (App roles de Azure AD, claim `roles`)
| Rol | Endpoints permitidos |
|---|---|
| `DESCARGA` | solo `GET /api/tickets/{id}/download`, `/user/{userId}/download`, `/event/{eventId}/download` |
| `GESTOR` | el resto de `/api/**` (generar, subir, consultar, modificar, eliminar, estadísticas, colas) |

## Endpoints
`/api/tickets` (POST, GET) · `/api/tickets/{id}` (GET, PUT, DELETE) · `/{id}/upload` · `/{id}/download` ·
`/user/{userId}/download` · `/event/{eventId}/download` · `/api/events/{eventId}/stats` ·
`/api/queue/consume` (POST) · `/api/queue/status` · `/api/queue/errors` · `/api/queue/saved`.
Todos registrados en API Gateway (importar `api-tickets-openapi.json`) con authorizer JWT de Azure AD.

## Variables de entorno
| Variable | Uso |
|---|---|
| `JWT_ISSUER`, `JWT_AUDIENCE` | validación del token de Azure AD |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Base relacional en la nube, ej. `jdbc:postgresql://<endpoint-rds>:5432/ticketsdb` (si no se define, H2 local para desarrollo) |
| `RABBITMQ_HOST/PORT/USER/PASSWORD` | conexión a RabbitMQ |
| `S3_BUCKET`, `AWS_REGION` | S3 |

Secrets de GitHub Actions: `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `EC2_HOST`, `EC2_USER`, `EC2_SSH_KEY`, `S3_BUCKET`,
`AWS_REGION`, `JWT_ISSUER`, `JWT_AUDIENCE`, `DB_URL`, `DB_USER`, `DB_PASSWORD`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD`.

## Ejecutar
Local: `docker compose up -d --build` (con un `.env` propio, fuera de Git). Pruebas: `mvn verify`.
Despliegue: push a `main` → pipeline (test → Docker Hub → EC2, levantando también el contenedor de RabbitMQ).
Colección Postman: `CDY2204_Exp3_Postman_Collection.json` (completar variables; no guardar secretos).
