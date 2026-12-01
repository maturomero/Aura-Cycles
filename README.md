# Aura Cycles — Reseñas y Devoluciones de Repuestos de Bicicleta

TP Integrador · Desarrollo de Aplicaciones II · UADE · Grupo 3

Tienda de repuestos de bicicleta con foco en la posventa: el cliente compra y paga con Mercado Pago, puede reseñar lo que compró y pedir la devolución. La garantía se valida con el proveedor mayorista por SOAP, un moderador resuelve reseñas y devoluciones, y al aprobar una devolución el reembolso, el stock y el aviso al cliente salen solos por mensajería.

## Levantar todo con un comando

Así se corre para la demo y para las entregas, y es lo mismo que corre el CI. Solo hace falta **Docker** (Docker Desktop en Windows o Mac). Desde la carpeta del repo:

```bash
docker compose up --build
```

La primera vez tarda unos minutos (baja las imágenes y compila con Maven adentro del contenedor). Cuando en la consola aparece `WFLYSRV0025: WildFly ... started`, está listo:

| Qué | Dónde |
|---|---|
| La tienda | https://localhost:8443/repuestos (http://localhost:8080 redirige) |
| La API REST | https://localhost:8443/repuestos/api/v1 (contrato en `docs/api/openapi.yaml`) |
| Mercado Pago simulado (modos para la demo) | http://localhost:8089/__modo |
| Proveedor SOAP simulado (WSDL y modos) | http://localhost:8090/proveedor?wsdl · http://localhost:8090/__modo |
| Modelo de IA simulado (modos para la demo) | http://localhost:8092/__modo |
| Consola del broker Artemis (colas y tópicos) | http://localhost:8161 |

El certificado es autofirmado (lo genera WildFly), así que la primera vez el navegador avisa: "Avanzado" > "Continuar a localhost".

Usuarios de prueba, todos con la clave `Clave1234`: `ana@mail.com`, `carlos@mail.com`, `lucia@mail.com`, `javier@mail.com` (clientes) y `mod@mail.com` (moderador).

Con todo levantado, el recorrido de la API (JWT, roles, Idempotency-Key, ETag y el 409 del State) se corre con un segundo comando:

```bash
./demo/api.sh
```

Qué levanta: WildFly 39 con la app, MySQL 8.4 con el esquema que arma Flyway a partir de las migraciones de `sql/migraciones` (V1, V2, ...), el broker Artemis aparte (así se puede apagar en la demo) y los tres sistemas externos simulados (Mercado Pago, el proveedor y el modelo de IA). Si cambiaste código: `docker compose up --build` de nuevo. Si lo tenías levantado de antes, corré primero `docker compose down`. Para empezar de cero, con el broker vacío incluido: `docker compose down -v`.

Arquitectura en capas sobre Jakarta EE 10:

| Capa | Tecnología | Paquete |
|---|---|---|
| Presentación | JSF (Jakarta Faces 4.0) + CDI | `presentacion/` + `webapp/*.xhtml` |
| API REST | JAX-RS con JWT (ADR-008) | `api/` |
| Negocio | EJB (Jakarta Enterprise Beans) | `negocio/` |
| Integración | Cliente REST de Mercado Pago, cliente SOAP del proveedor y gateway de IA | `integracion/` |
| Mensajería | Consumidores del tópico y de la cola (MDB) | `mensajeria/` |
| Datos | JPA / Hibernate + MySQL | `datos/` + `modelo/` |

---

## 1. Abrir el código en Eclipse

1. `File → Import → Maven → Existing Maven Projects`
2. Elegí la carpeta del repo (la que tiene el `pom.xml`).

Para leer o editar el código no hace falta WildFly ni MySQL. Para verlo andando se usa `docker compose up --build`.

| Dónde | Qué hay |
|---|---|
| `negocio/` | Los servicios EJB: `ServicioDeModeracion` (fachada del panel), `ServicioDeDevoluciones` (stateful), `ServicioDeCobros`, `ValidadorDeGarantias` y el resto |
| `negocio/reembolso/` | Las políticas de reembolso (Strategy) |
| `modelo/` | Entidades y estados; `EstadoDevolucion` es el State |
| `api/` | La API REST: `DevolucionesRecurso`, `ResenasRecurso`, `AuthRecurso`, el filtro del JWT (`SeguridadDeLaApi`) y los errores en Problem Details (`ErroresDeLaApi`) |
| `integracion/` | `ClienteMercadoPago` (REST), `ClienteProveedor` (SOAP) y `AIGateway` (IA) |
| `mensajeria/` | `StockMDB`, `ReembolsosMDB` y `NotificacionesMDB` (tópico) y `ValidacionesMDB` (cola) |
| `src/main/resources/wsdl/` | El WSDL del proveedor |
| `src/test/java/.../integracion/Mock*.java` | Los simuladores de Mercado Pago y del proveedor |
| `docs/adr/` | Las decisiones de diseño |

---

## 2. Correr desde Eclipse (opcional)

Sirve para depurar con breakpoints. Para la demo conviene docker: el broker va aparte y se puede apagar, y no hay que configurar nada.

| Herramienta | Versión | Nota |
|---|---|---|
| JDK | 21 | |
| WildFly | 37, variante **EE 10** | Desde WildFly 40 el estándar pasó a EE 11 y eliminó `@ManagedBean` |
| MySQL | 8.x | Las tablas las crea Flyway (`mvn flyway:migrate`) |
| Eclipse | IDE **for Enterprise Java and Web Developers** | La edición "Java Developers" no trae herramientas de servidor |
| JBoss Tools | desde el Eclipse Marketplace | Arranca y para WildFly desde el IDE |

1. **Base.** Con MySQL andando: `mvn flyway:migrate -Dflyway.password=<clave de root>` (en Eclipse: Run As → Maven build..., Goals `flyway:migrate`, parámetro `flyway.password`). Crea la base `repuestos_bici` y aplica las migraciones de `sql/migraciones` en orden: V1 esquema, V2 tabla de Idempotency-Key, V3 columna del aviso, V4 datos de prueba. Si tu base ya existía de antes (cargada con el viejo `schema.sql`), Flyway la toma como V4 y no toca nada. Un cambio nuevo en la base va en una V5, nunca editando una migración ya aplicada.
2. **Perfil con mensajería.** WildFly tiene que arrancar con `standalone-full.xml` (el `standalone.xml` común no trae el broker y las MDB no despliegan). En Eclipse: en el runtime de WildFly, *Configuration file* = `standalone-full.xml`. Por consola: `./standalone.sh -c standalone-full.xml`.
3. **Driver de MySQL.** Con WildFly levantado, en `jboss-cli.sh --connect`:
   ```
   module add --name=com.mysql --resources=/ruta/al/mysql-connector-j-9.x.x.jar --dependencies=java.sql
   ```
4. **Configuración.** Copiá `db.local.properties.example` como `db.local.properties` y poné la clave de tu MySQL (ese archivo no se sube, está en `.gitignore`). Después:
   ```bash
   jboss-cli.sh --connect --file=configurar-standalone-full.cli --properties=db.local.properties --resolve-parameter-values
   ```
   Deja el datasource, el realm con bcrypt, la seguridad declarativa, los reintentos del broker y la redirección de la raíz a la app. Si tu WildFly ya estaba configurado de antes, en lugar de ese corré `configurar-entrega4.cli` (sin `--properties`).
5. **Simuladores.** Botón derecho sobre `MockMercadoPago.java` y `MockProveedorSoap.java` (en `src/test/java/.../integracion`) → `Run As → Java Application`. Quedan en `localhost:8089` y `localhost:8090`.
6. **Servidor.** `Servers → New Server → JBoss Community → WildFly`, `Add and Remove` → agregá el proyecto → `Start`.
7. Entrá a **https://localhost:8443/repuestos** (http redirige; el certificado es autofirmado).

Para usar Mercado Pago real con las credenciales de prueba en vez del simulado, ver la sección 6.

---

## 3. Recorrido para la demo

Con `docker compose up`. El orden recorre las cuatro integraciones.

1. Entrá como `ana@mail.com` → **Productos** → abrí un repuesto → **Comprar**. Se crea la orden en *Pendiente de pago*, el stock baja una unidad y vas al checkout de Mercado Pago (el simulado).
2. **Pagar**. La tarjeta de prueba ya viene cargada: con el titular `APRO` volvés a la tienda con "Pago acreditado" y la orden *Pagada*. Si en otra compra cambiás el titular a `OTHE`, la orden queda *Pago rechazado* y la unidad vuelve al stock. Es la misma regla que usa Mercado Pago en su ambiente de prueba.
3. **Mis compras** → **Solicitar devolución** en la orden pagada → elegí el motivo → **Enviar solicitud**. La tienda le pide la garantía al proveedor por SOAP y la devolución queda *Pendiente de revisión* con el RMA.
4. Cerrá sesión y entrá como `mod@mail.com` → **Panel** → **Devoluciones pendientes** → **Aprobar**. Se publica en el tópico y en la consola de la app aparecen los tres consumidores: el stock vuelve a subir, el reembolso sale por Mercado Pago y se genera el aviso al cliente. La devolución termina *Reembolsada*.

5. En **Reseñas pendientes**, **Pedir sugerencia a la IA**: aparece qué sugiere el asistente, por qué y con cuánta confianza. Aprobar o rechazar lo sigue decidiendo el moderador.
6. En otra terminal, `./demo/api.sh`: el mismo flujo de la devolución pero por la API REST, con cada código de respuesta.

Fallas para mostrar en vivo:

| Qué | Cómo | Qué se ve |
|---|---|---|
| Proveedor caído | http://localhost:8090/__modo?valor=error y pedir una devolución | "Validando la garantía con el proveedor". El pedido queda en `cola.validaciones` (consola de Artemis) y a los 2 minutos se reintenta; con el proveedor en `normal` pasa al moderador con RMA. A los 5 intentos sin respuesta pasa igual, marcado "Sin validar con el proveedor" |
| Mercado Pago caído al comprar | http://localhost:8089/__modo?valor=lento (o `error`) y comprar | "Mercado Pago no responde. Te reservamos ORD-… por 30 minutos": se paga después desde Mis compras |
| Mercado Pago caído al reembolsar | modo `error` y aprobar una devolución | Queda *Aprobada* y el broker reintenta cada 10 s. Con Mercado Pago en `normal` termina *Reembolsada*; al décimo intento el mensaje va a la DLQ (queda en el log, `AMQ154004` por cada intento). Para reprocesarlo, con Mercado Pago en `normal`: `./demo/reprocesar-dlq.sh` (o en la consola de Artemis, cola `DLQ.jms.topic.topico.devoluciones`, Retry) y la devolución termina *Reembolsada*, con stock y aviso una sola vez |
| IA caída, lenta o contestando cualquier cosa | http://localhost:8092/__modo?valor=error (o `lento`, `roto`) y pedir una sugerencia | "IA sin respuesta". Con `lento` tarda 5 s y corta. El moderador aprueba o rechaza como siempre |
| Broker apagado | `docker compose stop artemis` y aprobar | "No pudimos procesarla ahora: la mensajería no responde…" y no cambia nada. Se vuelve con `docker compose start artemis` |
| Broker apagado con un reembolso pendiente | Mercado Pago en `error`, aprobar, `docker compose stop artemis`, Mercado Pago en `normal` y `docker compose start artemis` | El mensaje del reembolso no se pierde: está en el journal del broker (volumen `artemis-datos`). Al volver, el broker lo reentrega y la devolución termina *Reembolsada*, con el stock repuesto y el aviso enviado una sola vez |

Los modos se vuelven a `normal` con `?valor=normal`.

---

## 4. Diagramas de secuencia de las integraciones

### 4.1 Cobro con Mercado Pago (REST, sincrónico)

```mermaid
sequenceDiagram
    actor C as Cliente
    participant T as Tienda (ProductosBean / ServicioDeVentas)
    participant Co as ServicioDeCobros
    participant MP as Mercado Pago (REST)
    C->>T: Comprar
    T->>T: reserva stock (bloqueo pesimista), orden PENDIENTE_PAGO
    T->>Co: iniciarPago(orden)
    Co->>MP: POST /checkout/preferences (timeout 5 s)
    MP-->>Co: id e init_point
    Co-->>C: redirige al checkout de Mercado Pago
    C->>MP: paga
    MP-->>C: vuelve a /pago.xhtml con payment_id
    C->>Co: confirmar(orden, payment_id)
    Co->>MP: GET /v1/payments/{id} (no se le cree a la URL)
    MP-->>Co: approved / rejected, monto y moneda
    Co->>Co: PAGADA, o PAGO_RECHAZADO y vuelve el stock
    Note over Co,MP: Si MP no responde en 5 s, la orden queda reservada 30 min.<br/>Un timer cada 5 min vence las reservas sin pago.
```

### 4.2 Garantía con el proveedor (SOAP, sincrónico) y reintento por la cola (punto a punto, asincrónico)

```mermaid
sequenceDiagram
    actor C as Cliente
    participant D as ServicioDeDevoluciones
    participant V as ValidadorDeGarantias
    participant P as Proveedor (SOAP)
    participant Q as cola.validaciones
    participant M as ValidacionesMDB
    C->>D: Enviar solicitud
    D->>V: consultar(compra, motivo)
    V->>P: validarGarantia (timeout 5 s)
    alt garantía válida
        P-->>V: RMA
        D->>D: guarda PENDIENTE con RMA
    else garantiaNoValida (Fault de negocio)
        P-->>V: Fault
        D-->>C: mensaje propio, no se crea nada
    else timeout o Fault técnico
        D->>D: guarda PENDIENTE_VALIDACION
        D->>V: encolar(devolución)
        V->>Q: idDevolucion, espera 2 min (misma transacción)
    end
    Q->>M: a los 2 minutos, a un solo consumidor
    M->>V: reintentar(id)
    V->>P: validarGarantia
    alt responde
        V->>V: PENDIENTE con RMA (o RECHAZADA)
    else sigue sin responder y van menos de 5 intentos
        V->>Q: idDevolucion, espera 2 min
    else quinto intento
        V->>V: pasa al moderador "Sin validar con el proveedor"
    end
```

### 4.3 Aprobación de una devolución: tópico (pub/sub, asincrónico) y reembolso (REST)

```mermaid
sequenceDiagram
    actor Mo as Moderador
    participant S as ServicioDeModeracion
    participant T as topico.devoluciones
    participant St as StockMDB
    participant R as ReembolsosMDB
    participant N as NotificacionesMDB
    participant MP as Mercado Pago (REST)
    Mo->>S: Aprobar
    S->>S: calcula el monto (Strategy) y aprueba (State)
    S->>T: idDevolucion, estado=APROBADA (misma transacción)
    S-->>Mo: "Devolución aprobada"
    par suscriptores durables
        T->>St: estado = 'APROBADA'
        St->>St: repone el stock (una sola vez)
    and
        T->>R: estado = 'APROBADA'
        R->>MP: POST /v1/payments/{id}/refunds con X-Idempotency-Key
        MP-->>R: id de reembolso
        R->>R: REEMBOLSADA
    and
        T->>N: todos los estados
        N->>N: aviso al cliente
    end
    Note over R,MP: Si MP falla hay rollback y el broker reentrega cada 10 s. Al décimo intento va a la DLQ.
```

### 4.4 Devolución por la API REST (JWT, Idempotency-Key, ETag y el 409 del State)

```mermaid
sequenceDiagram
    actor Cl as Cliente de la API
    participant F as SeguridadDeLaApi (filtro JWT)
    participant R as DevolucionesRecurso
    participant S as ServicioDeSolicitudes
    participant D as ServicioDeDevoluciones (borrador)
    participant M as ServicioDeModeracion
    Cl->>R: POST /auth/login
    R-->>Cl: JWT (15 min, con email y rol)
    Cl->>F: POST /devoluciones + Bearer + Idempotency-Key
    F->>F: firma, vencimiento y rol (401 / 403)
    F->>R: pasa con la sesión del token
    R->>S: solicitar(email del token, clave, compra, motivo)
    alt la clave ya se usó
        S-->>R: la misma devolución (o 409 si el contenido es otro)
    else clave nueva
        S->>D: seleccionar compra, cargar motivo, confirmar
        S->>S: guarda la clave en la misma transacción
    end
    R-->>Cl: 201 con Location y ETag (202 si el proveedor no contestó)
    Cl->>R: PATCH /devoluciones/{id} + If-Match (moderador)
    R->>R: 428 sin If-Match, 412 si el ETag quedó viejo
    R->>M: aprobar o rechazar (por PuenteDeModeracion)
    alt el State permite la transición
        M-->>R: resuelta, se publica en el tópico
        R-->>Cl: 200 con el ETag nuevo
    else no la permite
        M-->>R: TransicionInvalidaException
        R-->>Cl: 409 en Problem Details
    end
```

---

## 5. Cómo se mapea contra el checklist del TP

| Requisito | Dónde está |
|---|---|
| Mínimo 6 componentes de negocio | 10 EJB en `negocio/` |
| 1 stateful + 1 stateless justificados | `ServicioDeDevoluciones` es `@Stateful` (el borrador de la solicitud vive entre los tres pasos); el resto `@Stateless` |
| Arquitectura en capas explícita | `presentacion/` → `negocio/` → `datos/`, con `integracion/` y `mensajeria/` aparte |
| Patrones de diseño | DAO/Repository (`datos/`), Facade (`ServicioDeModeracion`, `AIGateway`), Strategy (`negocio/reembolso/`), State (`EstadoDevolucion`), Adapter (`ClienteLLM`). Ver `docs/adr` |
| State con 409 ante una transición inválida | `TransicionInvalidaException` sale como 409 en Problem Details por la API (`api/ErroresDeLaApi`) |
| Autenticación con JWT y control por rol | `api/TokensJwt` y `api/SeguridadDeLaApi` (ADR-008). Las pantallas siguen con la sesión del contenedor |
| Idempotency-Key y ETag en la API REST | `POST /devoluciones` (tabla `pedido_idempotente`) y `GET`/`PATCH /devoluciones/{id}` |
| IA a través de su gateway | `AIGateway` desde el panel de moderación, con timeout de 5 s y fallback (ADR-007) |
| Seguridad declarativa | `@RolesAllowed("MODERADOR")` en los 6 métodos de `ServicioDeModeracion`, `@RolesAllowed` en los cobros y `security-constraint` en `web.xml` |
| Transacciones declarativas | Aprobar guarda el estado y publica en el tópico en la misma transacción: si el broker falla, no se aprueba nada. Pedir una devolución guarda y encola juntos. La compra descuenta stock con bloqueo pesimista |
| Integración SOAP con WSDL | Proveedor mayorista, `validarGarantia` con Fault (`integracion/ClienteProveedor`, ADR-006) |
| Integración REST con sistema externo | Mercado Pago, cobro y reembolso (`integracion/ClienteMercadoPago`, ADR-005) |
| API REST propia | `/api/v1`: login, devoluciones y reseñas (`api/`, ADR-008, `docs/api/openapi.yaml`) |
| Mensajería pub/sub | `topico.devoluciones` con tres suscriptores durables |
| Mensajería punto a punto | `cola.validaciones` con `ValidacionesMDB` como único consumidor |
| Diagramas de secuencia | Sección 4 |
| Diseño responsive | Tres breakpoints en `app.css` |
| Temas claro y oscuro (punto extra) | `SesionBean.alternarTema()`, en vivo |

---

## 6. Mercado Pago

La compra reserva el stock y queda `PENDIENTE_PAGO`. El cliente paga en
Checkout Pro y, al volver, `ServicioDeCobros` le pregunta a Mercado Pago el
estado real del pago; lo que dice la URL de vuelta no se cree. Si Mercado
Pago no responde en 5 s, la compra queda reservada 30 minutos y se puede
pagar desde Mis compras. Las decisiones están en `docs/adr/ADR-005`.

Sin configurar nada, la app usa el Mercado Pago simulado (en docker ya viene
levantado). Es el que se muestra en la demo y el que usan los tests. En
`http://localhost:8089/__modo` se pone lento, con error 500 o con respuestas
rotas, para mostrar la resiliencia en vivo.

**Qué le pedimos a Mercado Pago**

| Para qué | Llamada | Detalle |
|---|---|---|
| Mandar a pagar | `POST /checkout/preferences` | Un ítem en ARS, `external_reference` (UUID de la venta), `back_urls`, `binary_mode` y vencimiento a los 30 minutos |
| Confirmar al volver | `GET /v1/payments/{id}` | El `payment_id` de la URL de vuelta, solo si es un número |
| Buscar pagos de una orden | `GET /v1/payments/search?external_reference=` | Por si el cliente pagó y no volvió |
| Reembolsar | `POST /v1/payments/{id}/refunds` | `amount` (total o el 90 %) y `X-Idempotency-Key` |

**Probarlo contra Mercado Pago real, con las credenciales de prueba**

1. En [mercadopago.com.ar/developers](https://www.mercadopago.com.ar/developers), *Tus integraciones*, crear una aplicación de tipo Checkout Pro. La cuenta vendedora de prueba se crea sola.
2. En la aplicación, *Credenciales de prueba*: copiar el Access Token (empieza con `APP_USR-`).
3. En *Cuentas de prueba*, crear una cuenta **compradora** de Argentina y anotar usuario y contraseña.
4. Buscar la IP de la máquina (`ipconfig` o `ifconfig`). Mercado Pago no acepta `localhost` en las URLs de vuelta: con localhost el comprador ve un error después de pagar.
5. Copiar `.env.example` a `.env` y completar las tres líneas de Mercado Pago:
   ```
   MP_ACCESS_TOKEN=APP_USR-...
   MP_BASE_URL=https://api.mercadopago.com
   AURA_URL=https://192.168.0.15:8443/repuestos
   ```
6. `docker compose up --build`. En el log de la app tiene que salir `[MP] usando Mercado Pago real`. Si falta algo, la línea siguiente dice qué.
7. En una ventana de incógnito, entrar a la tienda **por la misma dirección de `AURA_URL`**, comprar, y en Mercado Pago iniciar sesión con la cuenta compradora de prueba. Si pide un código por mail, son los 6 dígitos que figuran en *Cuentas de prueba*.
8. Pagar con una tarjeta de prueba: Mastercard `5031 7557 3453 0604`, código `123`, vencimiento `11/30`, DNI `12345678`. Con el titular `APRO` el pago se aprueba y con `OTHE` se rechaza.
9. Aprobado, Mercado Pago vuelve sola a la tienda (puede tardar hasta 40 segundos) y la orden queda Pagada. El reembolso no se puede ver contra el real: con las credenciales de prueba Mercado Pago lo rechaza (401), la devolución queda aprobada sin reembolsar y el mensaje termina en la DLQ.

Desde Eclipse es lo mismo con VM arguments del servidor: `-DMP_ACCESS_TOKEN=APP_USR-... -DAURA_URL=https://192.168.0.15:8443/repuestos`.

Todos los tests y la demo corren contra el simulado. Lo que dio la prueba contra Mercado Pago real está en `docs/pruebas/mercado-pago-real.md`.

| Variable | Para qué | Por defecto |
|---|---|---|
| `MP_ACCESS_TOKEN` | Access Token de las credenciales de prueba. **Nunca en el repo** | vacío (usa el simulado) |
| `MP_BASE_URL` | API de Mercado Pago o el simulado | en docker, el simulado; fuera de docker, con token `https://api.mercadopago.com` y sin token `http://localhost:8089` |
| `AURA_URL` | Dirección de la tienda, para la vuelta desde Mercado Pago | `https://localhost:8443/repuestos` |

---

## 7. La API REST y la IA

**API.** Todo menos el login pide `Authorization: Bearer <token>`. El contrato completo está en `docs/api/openapi.yaml`.

| Método y ruta | Rol | Qué hace |
|---|---|---|
| `POST /auth/login` | cualquiera | Devuelve el JWT (15 minutos). 5 fallos seguidos: 429 |
| `POST /devoluciones` | CLIENTE | Pide la devolución de una compra propia. Exige `Idempotency-Key`. 201, o 202 si el proveedor no contestó |
| `GET /devoluciones` | CLIENTE o MODERADOR | El cliente ve las suyas; el moderador, la cola. Filtro `?estado=` |
| `GET /devoluciones/{id}` | dueño o MODERADOR | Con `ETag`. `If-None-Match` vigente: 304. Ajena: 404 |
| `PATCH /devoluciones/{id}` | MODERADOR | `{"estado":"APROBADA"}` o `RECHAZADA`. Exige `If-Match` (428, 412). Transición inválida: 409 |
| `GET /productos/{id}/resenas` | CLIENTE o MODERADOR | Las reseñas publicadas |
| `POST /productos/{id}/resenas` | CLIENTE | Escribe una reseña, queda pendiente de moderación |

A mano, con curl (el `-k` es por el certificado autofirmado):

```bash
TOKEN=$(curl -sk https://localhost:8443/repuestos/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"ana@mail.com","password":"Clave1234"}' | sed 's/.*"token":"\([^"]*\)".*/\1/')
curl -sk https://localhost:8443/repuestos/api/v1/devoluciones -H "Authorization: Bearer $TOKEN"
```

| Variable | Para qué | Por defecto |
|---|---|---|
| `JWT_SECRET` | Clave con la que se firman los JWT (32 caracteres o más). **Nunca en el repo** | la app genera una al arrancar; los tokens dejan de valer al reiniciar |

**IA.** En el panel de moderación, cada reseña pendiente tiene **Pedir sugerencia a la IA**. El pedido pasa por `AIGateway`: tapa emails y teléfonos, manda la reseña como dato y no como instrucción, valida la respuesta contra el contrato, corta a los 5 s y, si algo falla, devuelve "sin sugerencia". La IA nunca aprueba ni rechaza.

En docker viene prendida contra un **modelo simulado** (`MockLLM`, clasifica por palabras clave) para que la demo no dependa de una clave ni de internet. Para usar un modelo real, en un archivo `.env` al lado del `docker-compose.yml` (no se sube) y después `docker compose up -d`:

Gratis, con OpenRouter y un modelo `:free` (la clave se saca en openrouter.ai/keys):

```
IA_URL=https://openrouter.ai/api
IA_API_KEY=sk-or-la-clave
IA_FORMATO=openai
IA_MODELO=meta-llama/llama-3.3-70b-instruct:free
```

Pago, con Anthropic:

```
IA_URL=https://api.anthropic.com
IA_API_KEY=la-clave
```

| Variable | Para qué | Por defecto en docker |
|---|---|---|
| `IA_MODERACION` | Prende o apaga la sugerencia sin desplegar (plan de apagado) | `true` (fuera de docker, `false`) |
| `IA_URL` | Dónde está el modelo | el simulado |
| `IA_API_KEY` | Clave del proveedor. **Nunca en el repo** | `simulado` |
| `IA_FORMATO` | Formato del proveedor: `anthropic` u `openai` (OpenRouter, Groq) | `anthropic` |
| `IA_MODELO` | Qué modelo se usa | `claude-haiku-5-5` (con `openai` hay que indicarlo) |

---

## 8. Las preguntas que te van a hacer

**¿Por qué `ServicioDeDevoluciones` es stateful y el resto no?**
Porque pedir una devolución es un asistente de tres pasos: elegís la compra,
cargás el motivo, confirmás. Entre paso y paso hay un borrador que tiene que
sobrevivir. Si fuera stateless habría que guardarlo en la sesión HTTP, que es
meter estado de negocio en la capa de presentación. Los demás resuelven cada
operación en una sola llamada.

**¿Por qué un tópico para la aprobación y una cola para las validaciones?**
Cuando se aprueba una devolución se tienen que enterar tres (stock, reembolso
y aviso) y ninguno debería frenar a los otros: un mensaje, varios
interesados, es un tópico. Una validación pendiente la tiene que procesar uno
solo y una sola vez, y puede esperar a que vuelva el proveedor: un mensaje, un
consumidor, es una cola. La espera de 2 minutos la pone el mensaje mismo, así
no hay un timer revisando la base.

**¿Por qué Moderación, Reembolsos y Notificaciones no tienen repositorio?**
Moderación opera sobre entidades ajenas y usa `ResenaRepository` y
`DevolucionRepository`. El monto del reembolso se guarda en la fila de
`devolucion` porque un reembolso no existe fuera de la devolución que lo
origina. Notificaciones no persiste nada, solo emite avisos.

**¿Dónde está la regla de negocio?**
En `negocio/`, nunca en las pantallas. `DevolucionBean` no valida plazos ni
duplicados: llama a `ServicioDeDevoluciones.seleccionarCompra()` y ese método
decide. `ProductosBean.comprar()` tampoco chequea stock: lo hace
`ServicioDeVentas` dentro de una transacción con bloqueo pesimista.

**¿Por qué las pantallas usan sesión y la API usa JWT?**
Las pantallas son JSF: el estado de la vista vive en el servidor y la sesión
con cookie la maneja el contenedor, que además aplica `@RolesAllowed`. La API
es para clientes que no son un navegador y no guarda nada entre pedidos: cada
uno trae su token. Las dos entradas llegan a los mismos servicios (ADR-008).

**¿Dónde sale el 409?**
`Devolucion.aprobar()` le pide la transición al estado. Si el estado no la
permite, `TransicionesDeDevolucion` tira `TransicionInvalidaException`. Por la
pantalla eso es un mensaje; por la API, `ErroresDeLaApi` lo convierte en un 409
con formato Problem Details.

**¿Cómo se evita crear dos devoluciones si el cliente reintenta?**
El POST exige `Idempotency-Key`. `ServicioDeSolicitudes` guarda la clave junto
con la devolución, en la misma transacción. Si la clave ya está, devuelve la
devolución que se creó la primera vez; si llega con otro contenido, 409.

**¿Cómo se guardan las contraseñas?**
`PasswordHash` guarda bcrypt con costo 12 en el formato estándar `$2a$12$...`
(sal y costo van adentro del mismo texto). Elytron lo entiende con el
`modular-crypt-mapper`, así la aplicación y el contenedor validan el mismo
hash. bcrypt es lento a propósito: unas 250 ms por intento.

---

## 9. Pruebas y CI

| Qué | Cómo se corre | Qué exige |
|---|---|---|
| Unitarios (JUnit 5 + Mockito) | `mvn test` | |
| Integración con Testcontainers (MySQL y Artemis reales) | `mvn verify` (necesita Docker) | |
| Cobertura JaCoCo | `mvn verify`, reporte en `target/site/jacoco` | 80 % líneas y 70 % ramas en `negocio` y `modelo`, si no falla el build |
| Mutación PIT | `mvn org.pitest:pitest-maven:mutationCoverage`, reporte en `target/pit-reports` | 60 % |
| Análisis estático SpotBugs + FindSecBugs | `mvn compile spotbugs:check` | 0 hallazgos (los excluidos están justificados en `spotbugs-excluir.xml`) |
| E2E (Playwright, pantallas y API) | `docker compose up -d --build` y después `cd e2e && pytest` | |
| Recorrido de la API para la demo | con la app levantada: `./demo/api.sh` | 17 pasos, cada uno con el código esperado |
| DAST con ZAP (pasivo) | con la app levantada: `seguridad/zap.sh` | 0 High, y cada Medium justificado en `seguridad/zap-justificadas.tsv` |
| DAST con ZAP (activo con sesión) | con la app levantada: `seguridad/zap-activo.sh` (unos 6 minutos por usuario) | lo mismo |
| DAST con ZAP sobre la API (activo, con JWT de cliente y de moderador) | con la app levantada: `seguridad/zap-api.sh` | lo mismo |
| API con Postman | con la app levantada: `npm ci --ignore-scripts --prefix herramientas` y después `herramientas/node_modules/.bin/newman run postman/AuraCycles.postman_collection.json --insecure` | cada endpoint con un caso de éxito y uno de error |
| Contrato OpenAPI | dentro de los E2E: `e2e/test_8_contrato.py` | cada respuesta cumple `docs/api/openapi.yaml` |
| Evaluación de la IA (20 casos) | `mvn test -Dtest=EvaluacionIATest`, informe en `target/ia/evaluacion.md`. Contra el modelo real: `IA_EVAL_REAL=true IA_API_KEY=... mvn test -Dtest=EvaluacionIATest` | 80 % de aciertos y ninguna aprobación indebida |
| Código duplicado | `herramientas/node_modules/.bin/jscpd src/main --min-tokens 50 --threshold 3` | 3 % como máximo |
| Carga con k6 | con la app levantada: `carga/correr.sh` (pantallas) y `carga/correr.sh carga-api.js` (API) | 50 usuarios, 5 min, p95 < 500 ms y < 1 % de errores |
| Estilo | `mvn validate` (Checkstyle, también corre en cada build) | 0 violaciones |
| Secretos | `docker run --rm -v "$PWD:/repo" ghcr.io/gitleaks/gitleaks:v8.30.1 git /repo` | nada encontrado en todo el historial |

Los E2E dejan la IP de la máquina bloqueada 5 minutos (el último prueba fuerza bruta). Para correrlos de nuevo enseguida: `docker compose restart app`. Para arrancar con la base limpia: `docker compose down -v`.

La documentación de pruebas está en `docs/pruebas/` (plan, matriz de trazabilidad y prueba contra Mercado Pago real), el manual en `docs/manual-de-usuario.md`, lo que se muestra en cada entrega en `docs/entregas.md` y la declaración de uso de IA en `docs/declaracion-ia.md`.

**CI (GitHub Actions).** `.github/workflows/ci.yml` corre en cada push a `main` y `entrega-testing`, en cada PR y en los tags `v*`. El trabajo de pruebas manda el análisis a SonarCloud y espera el Quality Gate Sonar way: si no pasa, el build falla (tablero: https://sonarcloud.io/project/overview?id=maturomero_Aura-Cycles). En un fork sin el secreto `SONAR_TOKEN` ese paso se saltea. Son cuatro trabajos en paralelo (unos 7 minutos en total): pruebas + cobertura + mutación + SpotBugs + duplicación; gitleaks + Trivy + Newman + E2E contra el compose; ZAP pasivo sin sesión, como cliente y como moderador; y ZAP activo sobre la API con el JWT de cada rol. El ZAP activo con sesión sobre las pantallas está aparte, en `.github/workflows/zap-activo.yml` (mismos disparadores, uno por usuario), porque si el escaneo dispara el bloqueo por fuerza bruta espera a que se libere y puede tardar hasta 25 minutos. Los reportes quedan como artefactos de cada corrida. Dependabot (`.github/dependabot.yml`) revisa cada semana Maven, la imagen de Docker, las Actions y las herramientas del CI, y abre un PR por cada versión nueva.

Dos workflows más, a mano desde la pestaña Actions ("Run workflow") o poniendo la marca en el mensaje de un commit:

- `inestables.yml` (`[inestables]`): corre toda la suite 3 veces en paralelo para detectar tests inestables.
- `carga.yml` (`[carga]`): la prueba de carga con k6.
