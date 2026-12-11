package com.alonsoravanalrubenvelazquez;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import java.util.UUID;

public class OrdenHandler implements RequestHandler<SQSEvent, Void> {

    private static final ObjectMapper mapper = new ObjectMapper()
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);

    @Override
    public Void handleRequest(SQSEvent evento, Context context) {

        context.getLogger().log("Lambda Orden iniciada\n");

        if (evento == null || evento.getRecords() == null
                || evento.getRecords().isEmpty()) {

            context.getLogger().log(
                "ADVERTENCIA: No se recibieron mensajes\n"
            );

            return null;
        }

        for (SQSEvent.SQSMessage mensaje : evento.getRecords()) {

            String mensajeId = mensaje.getMessageId();

            try {

                context.getLogger().log(
                    "Mensaje recibido. ID SQS: " + mensajeId + "\n"
                );

                String contenido = mensaje.getBody();

                if (contenido == null || contenido.isBlank()) {
                    throw new IllegalArgumentException(
                        "El contenido del mensaje esta vacio"
                    );
                }

                JsonNode datos = mapper.readTree(contenido);

                if (datos == null || !datos.isObject()) {
                    throw new IllegalArgumentException(
                        "El mensaje debe contener un objeto JSON"
                    );
                }

                if (!"ORDEN_REGISTRADA".equals(
                        datos.path("evento").asText())) {

                    throw new IllegalArgumentException(
                        "Tipo de evento no valido"
                    );
                }

                JsonNode identificadorEvento = datos.get("eventoId");

                if (identificadorEvento == null
                        || !identificadorEvento.isTextual()) {

                    throw new IllegalArgumentException(
                        "El identificador del evento es obligatorio"
                    );
                }

                try {
                    String uuid = identificadorEvento.asText();

                    if (!UUID.fromString(uuid).toString().equalsIgnoreCase(uuid)) {
                        throw new IllegalArgumentException();
                    }

                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(
                        "El identificador del evento debe ser un UUID valido"
                    );
                }

                JsonNode orden = datos.path("orden");

                if (!orden.isObject()) {
                    throw new IllegalArgumentException(
                        "El mensaje no contiene los datos de la orden"
                    );
                }

                long ordenId = validarEnteroPositivo(orden, "id");

                long compradorId = validarEnteroPositivo(
                    orden, "compradorId"
                );

                long eventoId = validarEnteroPositivo(
                    orden, "eventoId"
                );

                long cantidad = validarEnteroPositivo(
                    orden, "cantidad"
                );

                if (cantidad > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException(
                        "La cantidad supera el limite permitido"
                    );
                }

                context.getLogger().log(
                    "Validacion de orden exitosa\n"
                );

                context.getLogger().log(
                    "Orden ID: " + ordenId + "\n" +
                    "Comprador ID: " + compradorId + "\n" +
                    "Evento ID: " + eventoId + "\n" +
                    "Cantidad: " + cantidad + "\n"
                );

                context.getLogger().log(
                    "Orden procesada correctamente. ID: "
                    + ordenId + "\n"
                );

            } catch (JsonProcessingException e) {

                context.getLogger().log(
                    "ERROR: Orden rechazada. JSON no valido."
                    + " ID SQS: " + mensajeId + "\n"
                );

            } catch (IllegalArgumentException e) {

                context.getLogger().log(
                    "ERROR: Orden rechazada. Motivo: "
                    + e.getMessage()
                    + ". ID SQS: " + mensajeId + "\n"
                );
            }
        }

        return null;
    }

    private long validarEnteroPositivo(
            JsonNode orden, String campo) {

        JsonNode valor = orden.get(campo);

        if (valor == null || valor.isNull()) {
            throw new IllegalArgumentException(
                "El campo " + campo + " es obligatorio"
            );
        }

        if (!valor.isIntegralNumber()
                || !valor.canConvertToLong()) {

            throw new IllegalArgumentException(
                "El campo " + campo + " debe ser un numero entero valido"
            );
        }

        long numero = valor.asLong();

        if (numero <= 0) {
            throw new IllegalArgumentException(
                "El campo " + campo + " debe ser mayor que cero"
            );
        }

        return numero;
    }
}
