# Eventos Tickets Secure

Versión **securitizada** del microservicio de reservas de eventos con tickets
(CDY2204 – Desarrollo Cloud Native, Experiencia 2, Semana 6).

Todos los endpoints están registrados en un **API Gateway de AWS** y protegidos con **tokens JWT emitidos por Azure AD**
(IDaaS). El backend Spring Boot vuelve a validar el token con **Spring Security** y autoriza según el rol, de modo que
el acceso directo a la EC2 también exige un token válido. Los tickets (PDF) se guardan en EFS y S3 como en la semana 3.

## Arquitectura

```
Cliente (Postman) ──1. token──▶ Azure AD (IDaaS)
        │
        └─2. Bearer JWT─▶ API Gateway (HTTP API + JWT authorizer) ─▶ EC2: contenedor Spring Boot (Spring Security) ─▶ EFS + S3
```

## Seguridad de los endpoints

Todos los endpoints de `/api/**` exigen un **token JWT válido** emitido por Azure AD (firma, vigencia, emisor y audiencia).
Solo `/actuator/health` es público, porque lo usa el pipeline para verificar el despliegue.

| Situación | Respuesta |
|---|---|
| Sin token o token inválido/vencido | `401 Unauthorized` |
| Token válido | acceso a los endpoints |

**Autorización por roles (opcional).** Con `JWT_ROLES_ENABLED=true` se leen los roles del claim indicado en `JWT_ROLE_CLAIMS`
(`roles` en Entra ID, `extension_consultaRole` en Azure AD B2C): `gestor` tiene acceso completo y `consulta` solo lectura (GET).
Un token válido sin el rol requerido recibe `403 Forbidden`.

Endpoints protegidos: `POST /api/tickets`, `POST /api/tickets/{id}/upload`, `PUT /api/tickets/{id}`, `DELETE /api/tickets/{id}`,
`GET /api/tickets`, `GET /api/tickets/{id}`, `GET /api/tickets/{id}/download`, `GET /api/tickets/user/{userId}/download`,
`GET /api/tickets/event/{eventId}/download` y `GET /api/events/{eventId}/stats`.

## Variables de entorno

| Variable | Descripción |
|---|---|
| `JWT_ISSUER` | Emisor esperado (`iss`), por ejemplo `https://login.microsoftonline.com/<tenant-id>/v2.0`. Las claves públicas se descubren desde ahí |
| `JWT_AUDIENCE` | Audiencia aceptada (`aud`): el *Application (client) ID* de la app registrada. Admite varios valores separados por coma |
| `JWT_JWK_SET_URI` | Opcional: URL de claves públicas, si no se quiere usar el descubrimiento por issuer |
| `JWT_ROLES_ENABLED` | `true` activa la autorización por roles (por defecto `false`) |
| `JWT_ROLE_CLAIMS` | Claims que contienen el rol, separados por coma |
| `S3_BUCKET`, `AWS_REGION`, `S3_AUTO_UPLOAD`, `EFS_PATH`, `DB_PATH` | Igual que en la semana 3 |

Sin `JWT_ISSUER` ni `JWT_JWK_SET_URI`, el backend rechaza todos los tokens (seguro por defecto).

## Secrets de GitHub

`DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `EC2_HOST`, `EC2_USER`, `EC2_SSH_KEY`, `S3_BUCKET`, `AWS_REGION`,
`JWT_ISSUER`, `JWT_AUDIENCE` y, opcionalmente, `JWT_JWK_SET_URI`, `JWT_ROLES_ENABLED` y `JWT_ROLE_CLAIMS`
(más las credenciales de AWS solo si no se usa el rol de la instancia).

## Pruebas

La colección `CDY2204_Exp2_Postman_Collection.json` incluye la obtención del token, las pruebas negativas
(sin token y token inválido → 401, backend directo sin token → 401) y todos los endpoints a través del API Gateway.
**No se deben guardar secretos (clientSecret, tokens) en el repositorio.**

## Pipeline

Igual que en la semana 3 (pruebas → imagen en Docker Hub → despliegue en EC2 con EFS montado en `/mnt/efs`),
pasando además las variables `JWT_*` al contenedor.
