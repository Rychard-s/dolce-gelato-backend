# Despliegue del backend en Render

Guía para publicar el backend de Dolce Gelato en [Render](https://render.com) con la base de datos en TiDB Cloud (compatible con MySQL) y el frontend en Netlify.

## Arquitectura

| Pieza | Dónde vive | URL |
|---|---|---|
| Frontend (Angular) | Netlify | `https://dolce-gelato-front.netlify.app` |
| Backend (Spring Boot, este repo) | Render, Web Service con Docker | `https://<nombre-del-servicio>.onrender.com` |
| Base de datos (MySQL) | TiDB Cloud Serverless, región `us-east-1` | `gateway01.us-east-1.prod.aws.tidbcloud.com:4000` |

Render solo ofrece Postgres administrado. Por eso la base de datos MySQL está en TiDB Cloud.

## Cambios realizados en el proyecto

### 1. `Dockerfile` (nuevo)

Render no tiene un runtime nativo de Java, así que el servicio se construye con Docker. El Dockerfile tiene dos etapas:

- **Compilación** (`eclipse-temurin:17-jdk`): descarga las dependencias y genera el `.jar` con `sh mvnw package -DskipTests`.
  - `-DskipTests`: el único test (`contextLoads`) levanta toda la app y necesita una base de datos, que no existe durante el build.
  - `sh mvnw`: el archivo `mvnw` no tiene permiso de ejecución en git.
- **Ejecución** (`eclipse-temurin:17-jre`): solo el JRE y el `.jar`, para una imagen más liviana.
  - `-XX:MaxRAMPercentage=75`: ajusta la memoria de Java al límite del contenedor (512 MB en el plan gratuito).
  - `-Duser.timezone=America/Lima`: los pedidos, cierres de turno, reportes y promociones usan `LocalDateTime.now()`. El contenedor viene en UTC, y sin esta opción las horas saldrían 5 horas adelantadas.

### 2. `.dockerignore` (nuevo)

Deja fuera de la imagen `target/`, `.git/` y los archivos del IDE.

### 3. Puerto (`application.properties`)

```properties
server.port=${PORT:8080}
```

Render indica en la variable `PORT` el puerto donde debe escuchar la app y la asigna solo, sin configurar nada. En local, si `PORT` no existe, se usa 8080 como antes.

### 4. CORS configurable (`application.properties` y `SecurityConfig.java`)

Antes el origen permitido estaba escrito en el código (`http://localhost:4200`), y el navegador bloqueaba las peticiones del frontend publicado. Ahora se lee de una propiedad:

```properties
cors.origenes=http://localhost:4200,https://dolce-gelato-front.netlify.app
```

```java
@Value("${cors.origenes}")
private List<String> origenesCors;
// ...
config.setAllowedOrigins(origenesCors);
```

- Para agregar otro dominio, súmalo a la lista separado por coma.
- Escribe cada dominio **sin `/` al final**. El navegador envía el origen sin barra y no coincidiría.

### 5. Conexión a TiDB Cloud (`application.properties`)

```properties
spring.datasource.url=jdbc:mysql://gateway01.us-east-1.prod.aws.tidbcloud.com:4000/dolce_gelato?createDatabaseIfNotExist=true&serverTimezone=America/Lima&sslMode=VERIFY_IDENTITY&enabledTLSProtocols=TLSv1.2,TLSv1.3
spring.datasource.username=<usuario de TiDB>
spring.datasource.password=<contraseña de TiDB>
```

- **Base `dolce_gelato`**, no `sys`: TiDB entrega una URL que apunta a `sys`, que es una base del sistema. La app crea `dolce_gelato` en el primer arranque (`createDatabaseIfNotExist=true`).
- **TLS obligatorio**: TiDB Cloud rechaza conexiones sin cifrar. `sslMode=VERIFY_IDENTITY` cifra la conexión y verifica el certificado del servidor con los certificados que ya trae Java.
- **Formato de la URL**: TiDB entrega `mysql://usuario:contraseña@host:puerto/base`. Java necesita el formato `jdbc:mysql://host:puerto/base`, con el usuario y la contraseña en propiedades aparte.

> **Advertencia:** por decisión del equipo, las credenciales están escritas en `application.properties` y el repositorio es **público**. Cualquiera que lea el repo puede entrar a la base de datos. Más abajo, en [Seguridad](#seguridad), está cómo pasarlas a una variable de entorno.

## Paso a paso en Render

### Requisitos

- Cuenta en Render vinculada a GitHub.
- Los cambios anteriores subidos (`git push`) a la rama `main` del repositorio que usará Render.
- La base TiDB Cloud activa.

### 1. Crear el Web Service

1. En el panel de Render: **New → Web Service**.
2. **Connect GitHub** y elige el repositorio `dolce-gelato-backend`.
3. Configura:

| Campo | Valor |
|---|---|
| Name | `dolce-gelato-backend` (forma parte de la URL) |
| Language | **Docker** |
| Branch | `main` |
| Region | **Virginia (US East)**, cerca de TiDB (`us-east-1`) y de Perú |
| Instance Type | Free |

4. En **Advanced**:

| Campo | Valor |
|---|---|
| Health Check Path | `/api/categorias` |
| Dockerfile Path | `./Dockerfile` (el valor por defecto) |
| Auto-Deploy | Yes: cada push a `main` vuelve a desplegar |
| Environment Variables | Ninguna. Render define `PORT` solo |

5. Haz clic en **Deploy Web Service**.

### 2. Seguir el despliegue

En la pestaña **Logs**:

1. Primero aparece la compilación con Maven. La primera vez tarda varios minutos porque descarga todas las dependencias.
2. Luego, el arranque de Spring. Busca estas líneas:
   - `Started BackendApplication`
   - `>>> Usuario de prueba creado: ...`: solo en el primer arranque.
   - `>>> Carta 2026 cargada: ...`: solo en el primer arranque.
3. El estado del servicio cambia a **Live**.

> **No reinicies ni despliegues de nuevo mientras corre el primer arranque.** La carta se carga una sola vez: si ya existen categorías, no vuelve a cargarse. Si el proceso se corta a mitad de camino, la carta queda incompleta (por ejemplo, sin promociones) y no se repara sola. En ese caso, consulta [Problemas comunes](#problemas-comunes).

### 3. Verificar

| Prueba | Resultado esperado |
|---|---|
| `https://<servicio>.onrender.com/api/categorias` | JSON con las categorías de la carta |
| `https://<servicio>.onrender.com/swagger-ui.html` | Documentación de la API |
| Iniciar sesión desde el frontend en Netlify | Login correcto, sin errores de CORS en la consola del navegador |

### 4. Conectar el frontend

En el proyecto Angular, cambia la URL de la API de producción (normalmente en `src/environments/environment.prod.ts`) a `https://<servicio>.onrender.com/api` y vuelve a desplegar en Netlify.

### 5. Primeros pasos después del despliegue

El primer arranque crea cuentas de prueba con contraseñas conocidas. **Cámbialas** de inmediato desde el panel de administración:

| Usuario | Contraseña inicial | Rol |
|---|---|---|
| `admin` | `admin123` | ADMIN |
| `atencion.manana` | `atencion123` | ATENCION |
| `atencion.tarde` | `atencion123` | ATENCION |
| `cocina` | `cocina123` | COCINA |
| `reparto` | `reparto123` | REPARTIDOR |
| `912345678` | `cliente123` | CLIENTE |

Si cambias una contraseña, la app no la vuelve a poner en los siguientes arranques: solo crea las cuentas que faltan.

## Plan gratuito de Render

- El servicio **se duerme tras unos 15 minutos sin uso**. La siguiente petición tarda alrededor de 1 minuto mientras Spring arranca. Para evitarlo hay que pasar a un plan de pago.
- El límite es de 512 MB de RAM. La opción `-XX:MaxRAMPercentage=75` del Dockerfile mantiene a Java dentro de ese límite.

## Problemas comunes

| Síntoma en los logs | Causa | Solución |
|---|---|---|
| `Communications link failure` | La app no llega a TiDB | Revisa host, puerto, usuario y contraseña, y que la base TiDB esté activa |
| `Access denied for user` | Usuario o contraseña incorrectos | Copia de nuevo las credenciales desde la consola de TiDB |
| Error de SSL o certificado | Falta TLS en la URL | Revisa que la URL tenga `sslMode=VERIFY_IDENTITY` |
| El navegador muestra un error de CORS | El dominio del frontend no está permitido | Agrega el dominio exacto, sin `/` final, a `cors.origenes` y despliega de nuevo |
| Faltan promociones o productos | El primer arranque se cortó | Borra la base (`DROP DATABASE dolce_gelato;` desde la consola SQL de TiDB) y reinicia el servicio en Render (**Manual Deploy → Restart**). Se perderán todos los datos |
| El build falla en `mvnw` | Problema descargando Maven o las dependencias | Vuelve a lanzar el despliegue (**Manual Deploy → Deploy latest commit**) |
| Horas corridas en pedidos o reportes | Falta la zona horaria | Revisa que el `ENTRYPOINT` del Dockerfile tenga `-Duser.timezone=America/Lima` |

## Seguridad

Pendientes conocidos, de mayor a menor riesgo:

1. **La contraseña de la base de datos está en el repositorio público.** Para sacarla sin cambiar nada más:
   - En `application.properties`: `spring.datasource.password=${DB_PASSWORD}`.
   - En Render: **Environment → Add Environment Variable**, con nombre `DB_PASSWORD` y la contraseña como valor.
   - En TiDB: cambia la contraseña, porque la anterior ya quedó en el historial de git.
2. **La app usa el usuario `root` de TiDB.** Es mejor crear un usuario con permisos solo sobre `dolce_gelato`.
3. **La clave JWT (`jwt.secreto`) también está en el repositorio.** Con ella, cualquiera puede generar tokens válidos, incluso de administrador. Se puede mover a una variable `JWT_SECRETO` de la misma forma que la contraseña.
4. **Contraseñas de las cuentas de prueba:** cámbialas después del primer arranque (paso 5).
5. **Swagger es público** (`/swagger-ui.html`): muestra todos los endpoints de la API.

## Mantenimiento

- **Desplegar cambios:** basta con hacer `git push` a `main`. Render construye y publica solo.
- **Cambios en las entidades:** `ddl-auto=update` crea tablas y columnas nuevas, pero no borra ni renombra las que ya existen. Antes de cambios grandes, haz un respaldo desde la consola de TiDB.
- **Desarrollo local:** `application.properties` ahora apunta a TiDB. Lo que pruebes desde tu PC escribe en la **base real**. Para usar un MySQL local, cambia temporalmente la URL, el usuario y la contraseña, y no subas ese cambio.
