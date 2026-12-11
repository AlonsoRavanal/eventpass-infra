# EventPass - Infraestructura

Repositorio de infraestructura del proyecto **EventPass**, desarrollado para la asignatura **Java: Diseño y Construcción de Soluciones Nativas en Nube**.

Contiene la configuración para ejecutar los cuatro microservicios mediante Docker Compose, desplegarlos de manera distribuida en Docker Swarm sobre Amazon EC2 y el código fuente de la función serverless encargada del procesamiento de eventos de órdenes mediante Amazon SQS y AWS Lambda.

## Arquitectura general

EventPass utiliza una arquitectura de microservicios con bases de datos MySQL independientes.

- Microservicio de Autenticación y Usuarios.
- Microservicio de Eventos.
- Microservicio de Órdenes.
- Microservicio de Tickets.
- Docker Compose y Docker Swarm.
- Amazon API Gateway, Amazon EC2 y Application Load Balancer.
- Amazon SQS, AWS Lambda y Amazon CloudWatch.
- Amazon S3 y AWS Systems Manager.
- GitHub Actions para CI/CD del microservicio de Órdenes.

El flujo cloud de Órdenes implementado en la evaluación es independiente del despliegue distribuido de Swarm:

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
├── .env.example
├── .gitattributes
├── .gitignore
├── docker-compose.yml
├── docker-stack.yml
├── README.md
├── scripts/
│   ├── swarm-init.sh
│   ├── swarm-join.sh
│   ├── swarm-deploy.sh
│   └── swarm-scale.sh
└── lambda/
    └── eventpass-procesar-ordenes/
        ├── pom.xml
        └── src/
            └── main/
                └── java/
                    └── ...
```

## Servicios

| Microservicio | Imagen | Puerto publicado | Base de datos |
|---|---|---:|---|
| Usuarios | `eventpass-usuarios:1.0` | 8081 | `usuariosdb` |
| Eventos | `eventpass-eventos:1.0` | 8082 | `eventosdb` |
| Órdenes | `eventpass-ordenes:1.0` | 8083 | `ordenesdb` |
| Tickets | `eventpass-tickets:1.0` | 8084 | `ticketsdb` |

Cada servicio dispone de su propia instancia de MySQL 8.4: `mysql-usuarios`, `mysql-eventos`, `mysql-ordenes` y `mysql-tickets`. Los puertos de MySQL no se publican al exterior.

## Requisitos y variables de entorno

Para el entorno local se requiere Docker Engine con Docker Compose (por ejemplo, Docker Desktop en Windows), los repositorios de los microservicios para construir las imágenes o las cuatro imágenes ya construidas.

Para el entorno Swarm se requieren dos instancias EC2 con Amazon Linux 2023, Docker Engine, conectividad privada entre ellas y acceso SSH autorizado. Las imágenes deben estar disponibles en ambos nodos antes de desplegar el stack mediante el procedimiento descrito más adelante.

Crear un archivo `.env` privado a partir de `.env.example` y completar sus valores:

| Variable | Descripción |
|---|---|
| `DB_ROOT_PASSWORD` | Contraseña root de MySQL |
| `DB_USER` | Usuario de aplicación de MySQL (distinto de root) |
| `DB_PASSWORD` | Contraseña del usuario de aplicación |
| `EVENTPASS_JWT_SECRET` | Secreto JWT de al menos 256 bits de acuerdo con la validación de Usuarios |
| `ORDENES_SQS_QUEUE_URL` | URL de la cola SQS del entorno AWS vigente |
| `AWS_REGION` | Región AWS; `us-east-1` en la configuración utilizada |

No almacenar secretos, claves SSH, tokens de incorporación a Swarm ni credenciales AWS en Git. El archivo `.env.example` es únicamente una plantilla sin valores sensibles.

## Docker Compose: ejecución local

El archivo `docker-compose.yml` levanta los cuatro microservicios y sus cuatro bases de datos mediante una red bridge común.

Con las imágenes ya construidas, desde la raíz de este repositorio y con el `.env` configurado:

```bash
docker compose up -d --no-build
docker compose ps
```

Si es necesario construir las imágenes, disponer primero de los cuatro repositorios de microservicios en las rutas indicadas por `build.context` en el Compose. Si los repositorios están junto a `eventpass-infra` y el archivo utiliza contextos `./ep-ms-java-*`, se debe ejecutar una copia del Compose desde la carpeta padre que contiene dichos repositorios, junto con su `.env`, o ajustar los contextos a la ubicación real. Desde esa ubicación:

```bash
docker compose build
docker compose up -d
docker compose ps
```

El estado esperado incluye cuatro microservicios activos y cuatro instancias MySQL saludables. Para detener el entorno local sin eliminar sus volúmenes:

```bash
docker compose down
```

### Pruebas locales

Consultar los servicios desde Postman o un cliente HTTP:

```http
GET http://127.0.0.1:8081/api/usuarios
GET http://127.0.0.1:8082/api/eventos
GET http://127.0.0.1:8082/api/regiones
GET http://127.0.0.1:8082/api/comunas
GET http://127.0.0.1:8083/api/ordenes
GET http://127.0.0.1:8084/api/tickets
```

Usuarios requiere un token Bearer válido para los endpoints protegidos. Una consulta sin token puede devolver `401 Unauthorized`.

Ejemplo de creación de una orden:

```http
POST http://127.0.0.1:8083/api/ordenes
Content-Type: application/json
```

```json
{
  "compradorId": 1,
  "eventoId": 1,
  "cantidad": 2
}
```

Utilizar identificadores válidos para el entorno. La publicación de mensajes requiere una cola SQS vigente y credenciales o permisos IAM adecuados; la ejecución local no garantiza por sí sola el funcionamiento del flujo AWS.

## Docker Swarm: despliegue distribuido en Amazon EC2

### 1. Diseño del clúster

El clúster está compuesto por un manager y un worker. Se emplea una red overlay denominada `eventpass_eventpass-network` (nombre de la red dentro del stack). A diferencia de Compose, Swarm distribuye las tareas entre los nodos y mantiene la cantidad de réplicas solicitada.

| Característica | Docker Compose | Docker Swarm |
|---|---|---|
| Entorno | Un host | Dos nodos EC2 |
| Red | Bridge | Overlay |
| Imágenes | Construcción local o imágenes existentes | Imágenes precargadas en ambos nodos |
| Despliegue | `docker compose up` | `docker stack deploy` |
| Arranque | `depends_on` y healthchecks | Reinicios de servicios y healthchecks de MySQL |
| Escalamiento | Contenedores en un host | Réplicas distribuidas entre nodos |

El stack define una réplica inicial por servicio. MySQL se mantiene en el manager mediante restricciones de ubicación para conservar los volúmenes locales; Tickets se ubica en el worker. Usuarios y Órdenes pueden ser asignados por Swarm a cualquiera de los nodos. Eventos admite como máximo una réplica por nodo, por lo que puede escalar de una a dos réplicas en este clúster.

Las cuatro bases de datos utilizan volúmenes independientes. Los reinicios de las aplicaciones permiten nuevos intentos de conexión cuando MySQL todavía se está inicializando; no constituyen una garantía de orden de arranque. La disponibilidad de réplicas de aplicación no implica alta disponibilidad de las bases de datos.

### 2. Preparación de EC2

Crear dos instancias Amazon Linux 2023 en la misma VPC, con arquitectura compatible con las imágenes (x86-64 en la implementación realizada), conectividad privada y espacio suficiente. En la implementación académica se utilizaron los nombres `eventpass-manager` y `eventpass-worker`.

Configurar un Security Group compartido con las siguientes reglas de entrada:

| Protocolo | Puerto | Origen |
|---|---:|---|
| TCP | 22 | IP pública autorizada del administrador |
| TCP | 2377 | Mismo Security Group |
| TCP | 7946 | Mismo Security Group |
| UDP | 7946 | Mismo Security Group |
| UDP | 4789 | Mismo Security Group |
| TCP | 8081-8084 | IP pública autorizada para las pruebas |

Los puertos internos de Swarm deben quedar restringidos a los nodos del clúster. Se requiere conectividad de salida para instalar paquetes y descargar imágenes.

Instalar Docker en ambas instancias:

```bash
sudo dnf install -y docker
sudo systemctl enable --now docker
sudo usermod -aG docker ec2-user
```

Cerrar la sesión SSH y volver a conectarse para aplicar la pertenencia al grupo. Verificar:

```bash
docker version
```

El repositorio debe estar disponible en las instancias para utilizar los scripts. Clonarlo mediante su URL real, con autorización de acceso si corresponde, o copiar `docker-stack.yml` y `scripts/` conservando la estructura de carpetas. Ejecutar los scripts desde la raíz del repositorio en Linux; no desde CMD de Windows. `.gitattributes` establece finales de línea LF para los scripts versionados.

### 3. Inicializar el manager e incorporar el worker

En un clúster nuevo, obtener la IPv4 privada del manager:

```bash
hostname -I
```

En el manager, reemplazar `IP_PRIVADA_MANAGER` por esa dirección:

```bash
bash scripts/swarm-init.sh IP_PRIVADA_MANAGER
```

El script ejecuta `docker swarm init --advertise-addr` y comprueba los nodos. Obtener el token de incorporación:

```bash
docker swarm join-token -q worker
```

En el worker, ejecutar con la IP privada del manager e introducir el token cuando sea solicitado:

```bash
bash scripts/swarm-join.sh IP_PRIVADA_MANAGER
```

En el manager, verificar:

```bash
docker node ls
```

El resultado esperado es un manager `Leader` y un worker, ambos `Ready` y `Active`. Estos pasos de inicialización no deben repetirse en un clúster ya configurado.

### 4. Preparar las imágenes en ambos nodos

El despliegue realizado utiliza imágenes locales, sin un registro externo para los microservicios. Desde el computador donde se construyeron las imágenes:

```bash
docker images
docker save -o eventpass-images.tar eventpass-usuarios:1.0 eventpass-eventos:1.0 eventpass-ordenes:1.0 eventpass-tickets:1.0
```

Transferir el archivo a las dos instancias mediante SCP, sustituyendo las rutas y direcciones por las reales:

```bash
scp -i "RUTA_CLAVE.pem" eventpass-images.tar ec2-user@IP_PUBLICA_MANAGER:/home/ec2-user/
scp -i "RUTA_CLAVE.pem" eventpass-images.tar ec2-user@IP_PUBLICA_WORKER:/home/ec2-user/
```

En cada instancia:

```bash
docker load -i /home/ec2-user/eventpass-images.tar
docker pull mysql:8.4
docker images
```

Verificar que las cuatro imágenes con etiqueta `1.0` y MySQL estén presentes en ambos nodos. Para reproducir exactamente una versión, comprobar que los identificadores de las imágenes coincidan. No subir el archivo TAR a GitHub. La exportación de imágenes no transfiere los datos de los volúmenes de MySQL.

### 5. Configurar el entorno en el manager

Docker Stack no carga automáticamente `.env` para interpolar variables. Exportar los valores antes de ejecutar el script de despliegue. Por ejemplo, desde Bash en el manager:

```bash
read -rsp "Contraseña root MySQL: " DB_ROOT_PASSWORD; echo
read -rp "Usuario MySQL: " DB_USER
read -rsp "Contraseña MySQL: " DB_PASSWORD; echo
read -rsp "Secreto JWT: " EVENTPASS_JWT_SECRET; echo
read -rp "URL SQS: " ORDENES_SQS_QUEUE_URL
export DB_ROOT_PASSWORD DB_USER DB_PASSWORD EVENTPASS_JWT_SECRET ORDENES_SQS_QUEUE_URL
export AWS_REGION=us-east-1
```

Para un entorno nuevo, si todavía no existe un secreto JWT, se puede generar uno aleatorio:

```bash
export EVENTPASS_JWT_SECRET="$(openssl rand -hex 32)"
```

Este comando genera 32 bytes aleatorios (256 bits), representados por 64 caracteres hexadecimales. Guardar el secreto de forma privada para reutilizarlo. No regenerarlo en cada despliegue: cambiarlo invalida los tokens anteriores. En un stack existente, reutilizar las contraseñas de MySQL compatibles con sus volúmenes ya inicializados.

La URL SQS y la región no otorgan permisos por sí mismas. Para publicar órdenes desde Swarm se debe configurar acceso IAM válido para las tareas de Órdenes (en cualquier nodo donde puedan ejecutarse).

### 6. Desplegar el stack

Desde la raíz del repositorio en el manager, con las variables exportadas:

```bash
bash scripts/swarm-deploy.sh
```

El script valida las variables requeridas y ejecuta el equivalente a:

```bash
docker stack config -c docker-stack.yml > /dev/null
docker stack deploy --resolve-image never -c docker-stack.yml eventpass
```

`--resolve-image never` evita consultar el registro para resolver las etiquetas durante el despliegue; por eso las imágenes deben estar disponibles en cada nodo que pueda ejecutar las tareas. No impide que Docker intente descargar una imagen si no está disponible localmente.

Verificar el despliegue:

```bash
docker stack ls
docker stack services eventpass
docker stack ps eventpass
```

Inicialmente se esperan ocho servicios y ocho réplicas. Si MySQL todavía se está inicializando, alguna aplicación puede reiniciarse. Revisar sus logs antes de escalar:

```bash
docker service logs --tail 50 eventpass_usuarios
```

No compartir logs o salidas de configuración que contengan datos sensibles.

### 7. Escalamiento dinámico

Desde el manager, comprobar la réplica inicial de Eventos y escalar a dos:

```bash
docker service ps eventpass_eventos
bash scripts/swarm-scale.sh eventos 2
```

El script ejecuta el escalamiento mediante:

```bash
docker service scale eventpass_eventos=2
docker service ps eventpass_eventos
docker stack services eventpass
```

Con `max_replicas_per_node: 1` y dos nodos disponibles, una réplica de Eventos se ejecuta en el manager y otra en el worker. Ambas comparten la base de datos de Eventos a través de la red overlay. El límite de este diseño es dos réplicas mientras solo existan dos nodos aptos.

El YAML conserva `replicas: 1` como configuración inicial para reproducir la demostración de escalamiento. Un nuevo despliegue del YAML puede restablecer esa cantidad. Para reducir el servicio voluntariamente a una réplica:

```bash
bash scripts/swarm-scale.sh eventos 1
```

### 8. Pruebas y evidencias

Desde el manager:

```bash
curl -4 -i --max-time 15 http://127.0.0.1:8081/api/usuarios
curl -4 -i --max-time 15 http://127.0.0.1:8082/api/eventos
curl -4 -i --max-time 15 http://127.0.0.1:8083/api/ordenes
curl -4 -i --max-time 15 http://127.0.0.1:8084/api/tickets
```

Desde el worker:

```bash
curl -4 -i --max-time 15 http://127.0.0.1:8082/api/eventos
docker ps
```

Ejecutar también `docker ps` en el manager. El routing mesh permite consultar los puertos publicados desde los nodos del clúster. Para pruebas externas en Postman, utilizar la IP pública vigente de un nodo y los puertos autorizados en el Security Group.

### Resultados obtenidos en AWS

La implementación fue comprobada con dos nodos EC2 y Docker Engine 25.0.18. El escalamiento manual produjo la convergencia del servicio de Eventos de `1/1` a `2/2`, sin reconstruir las imágenes. Se observaron ocho servicios con nueve tareas activas y cuatro bases de datos saludables.

Distribución observada al finalizar la prueba (las IP privadas corresponden a ese entorno y pueden cambiar en otro laboratorio):

```text
Manager (172.31.45.217)       Worker (172.31.30.62)
+-----------------------+     +-----------------------+
| MySQL Usuarios        |     | Usuarios              |
| MySQL Eventos         |     | Órdenes               |
| MySQL Órdenes         |     | Tickets               |
| MySQL Tickets         |     | Eventos.2             |
| Eventos.1             |     |                       |
+-----------------------+     +-----------------------+
           |                             |
           +-------- Red overlay --------+
```

| Comprobación | Resultado observado |
|---|---|
| Manager y worker | Ready / Active |
| Servicios del stack | 8 |
| Réplicas tras escalar | 9 de 9 |
| MySQL | 4 de 4 healthy |
| Eventos en ambos nodos | Una réplica por nodo |
| GET Eventos desde manager y worker | HTTP 200 |
| GET Órdenes desde manager | HTTP 200 |
| GET Tickets desde manager | HTTP 200 |
| GET Usuarios sin token | HTTP 401, acceso protegido |

Las consultas de Eventos, Órdenes y Tickets devolvieron listas vacías en las bases de datos nuevas. La prueba de Usuarios con JWT válido y la publicación SQS desde este stack no están acreditadas por estas consultas. Los comandos de Swarm fueron ejecutados manualmente; los scripts versionados reproducen esos pasos y deben validarse por separado antes de considerarlos probados.

Para registrar evidencias de la demostración: `docker node ls`, `docker stack ls`, `docker stack services eventpass`, `docker stack ps eventpass`, `docker service ps eventpass_eventos` antes y después de escalar, `docker ps` en ambos nodos y respuestas HTTP.

### Scripts disponibles

| Script | Lugar de ejecución | Función |
|---|---|---|
| `scripts/swarm-init.sh` | Manager nuevo | Inicializar Swarm con la IP privada recibida como argumento |
| `scripts/swarm-join.sh` | Worker nuevo | Incorporar el nodo solicitando el token de forma interactiva |
| `scripts/swarm-deploy.sh` | Manager | Validar variables y desplegar el stack |
| `scripts/swarm-scale.sh` | Manager | Modificar la cantidad de réplicas del servicio indicado |

Para retirar el stack, únicamente cuando se desee finalizar la demostración:

```bash
docker stack rm eventpass
```

Los volúmenes locales no se eliminan automáticamente con este comando. No borrar los volúmenes si se desea conservar las bases de datos.

## AWS Lambda

El repositorio incluye el código fuente de la función `eventpass-procesar-ordenes`, que implementa el procesamiento serverless asociado al flujo de Órdenes.

### Validación de órdenes

La función Lambda valida los mensajes recibidos desde Amazon SQS antes de registrar una orden como procesada.

Las validaciones implementadas incluyen:

- Formato JSON válido.
- Tipo de evento `ORDEN_REGISTRADA`.
- Identificador UUID del evento.
- Existencia del objeto `orden`.
- ID de la orden obligatorio y positivo.
- ID del comprador obligatorio y positivo.
- ID del evento obligatorio y positivo.
- Cantidad de entradas entera y mayor que cero.

Si los datos son válidos, Lambda registra el procesamiento exitoso en Amazon CloudWatch. En caso contrario, registra el motivo del rechazo sin marcar la orden como procesada.

Los mensajes inválidos se descartan de manera controlada, sin interrumpir el procesamiento de los demás mensajes.

#### Resultados de las pruebas

| Prueba | Resultado |
|---|---|
| Orden válida mediante prueba manual | Aprobada |
| ID de orden igual a cero | Rechazada correctamente |
| Cantidad igual a cero | Rechazada correctamente |
| Orden válida enviada desde SQS | Aprobada |
| Orden con cantidad negativa enviada desde SQS | Rechazada correctamente |

Las pruebas de integración fueron realizadas el 11 de diciembre de 2026 y sus resultados fueron comprobados mediante los registros de Amazon CloudWatch.

### Funcionamiento

El microservicio de Órdenes actúa como productor de mensajes. Al registrar una orden, el flujo implementado contempla:

1. Almacenar la orden.
2. Generar el evento `ORDEN_REGISTRADA`.
3. Publicar el mensaje en Amazon SQS.
4. Mantener el mensaje disponible en la cola para su procesamiento.
5. Ejecutar AWS Lambda mediante el origen de eventos configurado.
6. Procesar el mensaje y registrar la ejecución en Amazon CloudWatch.

```text
Microservicio de Órdenes -> Amazon SQS -> AWS Lambda -> CloudWatch Logs
```

## Amazon SQS

La cola utilizada por el proyecto se denomina `eventpass-ordenes`. Permite desacoplar el registro de órdenes de su procesamiento posterior, de modo que el productor no tenga que esperar a que el consumidor termine de procesar el mensaje.

## Despliegue de Lambda

La función utiliza el runtime Java 21. Desde el directorio `lambda/eventpass-procesar-ordenes/`, construir el proyecto Maven:

```bash
mvn clean package
```

Utilizar el artefacto JAR generado en `target/` para actualizar el código de la función Lambda desde AWS. Configurar la cola `eventpass-ordenes` como origen de eventos de Lambda, con los permisos requeridos.

## Prueba de integración cloud

En el entorno cloud de Órdenes con API Gateway, VPC Link, ALB y EC2 configurados, realizar una petición de creación de orden:

```http
POST https://<HOST_API_GATEWAY>/api/ordenes
Content-Type: application/json
```

```json
{
  "compradorId": 1,
  "eventoId": 1,
  "cantidad": 2
}
```

Utilizar la URL real de API Gateway, incluyendo el stage si corresponde, e identificadores válidos para ese entorno. El flujo esperado comprende API Gateway, VPC Link, ALB, Órdenes, MySQL, SQS, Lambda y CloudWatch. Verificar en los logs de CloudWatch que Lambda recibió y procesó el evento.

## Monitoreo

AWS CloudWatch permite revisar las invocaciones, errores, duración de ejecuciones y logs de Lambda, así como las solicitudes de los componentes cloud para los cuales se haya configurado el monitoreo. En el clúster Swarm se utilizan `docker service logs`, `docker stack services`, `docker stack ps` y los estados de salud de MySQL.

## CI/CD

El microservicio de Órdenes dispone de un pipeline CI/CD mediante GitHub Actions en su repositorio correspondiente. El flujo implementado es:

```text
Push -> Build -> Test -> Generación del JAR
     -> Publicación en Amazon S3
     -> Despliegue en EC2 mediante AWS Systems Manager
     -> Verificación HTTP
```

Este pipeline corresponde al despliegue cloud de Órdenes. El despliegue de Swarm descrito en este repositorio se realiza mediante los scripts y las imágenes precargadas; no se afirma que el pipeline de Órdenes actualice automáticamente el stack Swarm.

## Seguridad y limitaciones

En el despliegue cloud original de Órdenes, el acceso externo se realiza mediante API Gateway, VPC Link y ALB, evitando la exposición directa del microservicio al cliente. En el stack Swarm académico, los puertos 8081 a 8084 se publican para las pruebas autorizadas. Los puertos internos de Swarm se restringen al Security Group del clúster.

- Usuarios protege sus endpoints mediante JWT.
- No se publican los puertos de las bases de datos.
- Las credenciales y tokens no deben almacenarse en el repositorio.
- Las variables sensibles en el entorno de los servicios pueden ser consultadas por administradores de Docker. En producción se recomienda adaptar las aplicaciones para consumir Docker Secrets y utilizar HTTPS y permisos IAM de mínimo privilegio.
- Los volúmenes de MySQL son locales al manager; no existe replicación de las bases de datos ni alta disponibilidad de la capa de datos.
- El manager único es un punto de fallo del plano de control. El escalamiento de Eventos demuestra distribución de tareas, no alta disponibilidad integral del sistema.

## Referencias técnicas

- [Docker: despliegue de stacks en Swarm](https://docs.docker.com/engine/swarm/stack-deploy/)
- [Docker: incorporación de nodos](https://docs.docker.com/engine/swarm/join-nodes/)
- [Docker: redes overlay](https://docs.docker.com/engine/network/drivers/overlay/)
- [Docker: routing mesh](https://docs.docker.com/engine/swarm/ingress/)
- [Docker: interpolación de variables de entorno](https://docs.docker.com/compose/how-tos/environment-variables/variable-interpolation/)
- [Docker: referencia de docker stack deploy](https://docs.docker.com/reference/cli/docker/stack/deploy/)

## Repositorios del proyecto

- Microservicio de Autenticación y Usuarios.
- Microservicio de Eventos.
- Microservicio de Órdenes.
- Microservicio de Tickets.
- Repositorio de infraestructura y función serverless (este repositorio).

## Integrantes

- Alonso Ravanal
- Rubén Velázquez
