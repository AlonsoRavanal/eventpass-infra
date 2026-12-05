# EventPass - Infraestructura

Repositorio de infraestructura del proyecto **EventPass**, desarrollado para la asignatura **Java: Diseño y Construcción de Soluciones Nativas en Nube**.

Este repositorio contiene los archivos necesarios para levantar localmente los microservicios de EventPass mediante Docker Compose y el código fuente de la función serverless utilizada para procesar eventos de órdenes mediante **Amazon SQS y AWS Lambda**.

## Arquitectura general

EventPass utiliza una arquitectura distribuida basada en microservicios.

Los principales componentes son:

- Microservicio de Autenticación y Usuarios.
- Microservicio de Eventos.
- Microservicio de Órdenes.
- Microservicio de Tickets.
- Bases de datos MySQL independientes para cada microservicio.
- Amazon API Gateway.
- Amazon EC2.
- Application Load Balancer.
- Amazon SQS.
- AWS Lambda.
- Amazon CloudWatch.
- Amazon S3.
- GitHub Actions para CI/CD del microservicio de Órdenes.

El flujo cloud principal utilizado en la evaluación es:

```text
Cliente / Postman
        |
        v
Amazon API Gateway
        |
        v
VPC Link
        |
        v
Application Load Balancer
        |
        v
Microservicio de Órdenes - EC2
        |
        +------> MySQL
        |
        v
Amazon SQS
        |
        v
AWS Lambda
        |
        v
Amazon CloudWatch
```

## Estructura del repositorio

```text
eventpass-infra/
│
├── docker-compose.yml
├── README.md
│
└── lambda/
    └── eventpass-procesar-ordenes/
        ├── pom.xml
        └── src/
            └── main/
                └── java/
                    └── ...
```

## Docker Compose

El archivo `docker-compose.yml` permite levantar localmente los cuatro microservicios y sus respectivas bases de datos MySQL.

### Servicios

| Servicio | Puerto |
|---|---:|
| Usuarios | 8081 |
| Eventos | 8082 |
| Órdenes | 8083 |
| Tickets | 8084 |

Además, cada microservicio utiliza una instancia independiente de MySQL:

- `mysql-usuarios`
- `mysql-eventos`
- `mysql-ordenes`
- `mysql-tickets`

## Requisitos

Para ejecutar el entorno local se requiere:

- Docker Desktop.
- Docker Compose.
- Imágenes Docker de los microservicios de EventPass.
- Windows, Linux o macOS con soporte para Docker.

Para la integración del microservicio de Órdenes con AWS se utilizan además las siguientes variables de entorno:

```env
AWS_REGION=us-east-1
ORDENES_SQS_QUEUE_URL=<URL_DE_LA_COLA_SQS>
```

Las credenciales de AWS no deben almacenarse directamente en el repositorio.

## Ejecución local

Desde la carpeta raíz del repositorio ejecutar:

```bash
docker compose up -d
```

Para comprobar el estado de los contenedores:

```bash
docker compose ps
```

Una ejecución correcta debe mostrar los cuatro microservicios activos junto con sus cuatro bases de datos.

Ejemplo de distribución:

```text
usuarios          -> puerto 8081
eventos           -> puerto 8082
ordenes           -> puerto 8083
tickets           -> puerto 8084

mysql-usuarios    -> healthy
mysql-eventos     -> healthy
mysql-ordenes     -> healthy
mysql-tickets     -> healthy
```

Para detener los servicios:

```bash
docker compose down
```

## Pruebas locales

Una vez levantados los contenedores, algunos endpoints pueden probarse mediante Postman.

### Eventos

```http
GET http://localhost:8082/api/eventos
```

```http
GET http://localhost:8082/api/regiones
```

```http
GET http://localhost:8082/api/comunas
```

### Órdenes

```http
GET http://localhost:8083/api/ordenes
```

Para crear una orden:

```http
POST http://localhost:8083/api/ordenes
Content-Type: application/json
```

Ejemplo:

```json
{
  "compradorId": 1,
  "eventoId": 1,
  "cantidad": 2
}
```

### Tickets

```http
GET http://localhost:8084/api/tickets
```

## AWS Lambda

El repositorio incluye el código fuente de la función:

```text
eventpass-procesar-ordenes
```

Esta función implementa procesamiento serverless asociado al flujo de órdenes de EventPass.

### Funcionamiento

El microservicio de Órdenes actúa como productor de mensajes.

Cuando se registra una nueva orden:

1. El microservicio almacena la orden.
2. Se genera un evento `ORDEN_REGISTRADA`.
3. El mensaje se publica en Amazon SQS.
4. SQS mantiene el mensaje hasta que sea procesado.
5. La función Lambda se ejecuta automáticamente mediante el trigger configurado.
6. Lambda procesa el mensaje.
7. La ejecución queda registrada en Amazon CloudWatch.

El flujo es:

```text
Microservicio Órdenes
        |
        v
Amazon SQS
        |
        v
AWS Lambda
        |
        v
CloudWatch Logs
```

## Amazon SQS

La cola utilizada por el proyecto es:

```text
eventpass-ordenes
```

Su propósito es desacoplar el registro de órdenes del procesamiento posterior.

El uso de una cola permite que el microservicio productor no dependa de que el consumidor procese el evento inmediatamente.

## Despliegue de Lambda

La función se despliega utilizando el runtime de **Java 21** en AWS Lambda.

Antes del despliegue se debe construir el proyecto Maven:

```bash
mvn clean package
```

Luego se utiliza el artefacto JAR generado en:

```text
target/
```

para actualizar el código de la función Lambda desde AWS.

La función debe tener configurado como origen de eventos la cola:

```text
eventpass-ordenes
```

## Prueba de integración

Para probar el flujo completo en AWS se puede realizar una petición de creación de orden mediante API Gateway.

```http
POST https://<API_GATEWAY_URL>/api/ordenes
```

Body:

```json
{
  "compradorId": 1,
  "eventoId": 1,
  "cantidad": 2
}
```

El flujo esperado es:

```text
POST
 ↓
API Gateway
 ↓
VPC Link
 ↓
Application Load Balancer
 ↓
Microservicio Órdenes
 ↓
MySQL
 ↓
Amazon SQS
 ↓
AWS Lambda
 ↓
CloudWatch
```

En los logs de CloudWatch se puede verificar que Lambda recibió y procesó el evento generado por el microservicio.

## Monitoreo

AWS CloudWatch se utiliza para revisar:

- Invocaciones de Lambda.
- Errores.
- Duración de las ejecuciones.
- Logs generados por la función.
- Solicitudes recibidas mediante los componentes cloud configurados.

Esto permite comprobar el funcionamiento del flujo asíncrono y detectar posibles errores durante el procesamiento.

## CI/CD

El microservicio de Órdenes dispone de un pipeline CI/CD implementado mediante GitHub Actions en su repositorio correspondiente.

El pipeline realiza:

```text
Push
 ↓
Build
 ↓
Test
 ↓
Generación del JAR
 ↓
Publicación en Amazon S3
 ↓
Despliegue en Amazon EC2 mediante AWS Systems Manager
 ↓
Verificación HTTP
```

De esta manera el microservicio puede actualizarse automáticamente en el entorno cloud después de un cambio en el repositorio.

## Seguridad

La solución utiliza una arquitectura en la que el microservicio desplegado en EC2 no necesita exponerse directamente al cliente.

El acceso externo sigue el flujo:

```text
Internet
 ↓
API Gateway
 ↓
VPC Link
 ↓
Application Load Balancer
 ↓
EC2
```

Los Security Groups controlan qué componentes pueden comunicarse entre sí.

Las credenciales y secretos utilizados por AWS no deben almacenarse en código fuente ni subirse al repositorio.

## Repositorios del proyecto

La solución EventPass se divide en distintos repositorios:

- Microservicio de Autenticación y Usuarios.
- Microservicio de Eventos.
- Microservicio de Órdenes.
- Microservicio de Tickets.
- Repositorio de infraestructura y función serverless.

Este repositorio corresponde a los componentes compartidos de infraestructura.

## Integrantes

- Alonso Ravanal
- Rubén Velázquez