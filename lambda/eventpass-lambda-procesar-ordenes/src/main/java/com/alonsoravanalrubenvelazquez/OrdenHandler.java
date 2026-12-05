package com.alonsoravanalrubenvelazquez;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;

public class OrdenHandler implements RequestHandler<SQSEvent, Void> {

    @Override
    public Void handleRequest(SQSEvent evento, Context context) {
        context.getLogger().log(
            "Lambda Orden iniciada\n"
        );

        for (SQSEvent.SQSMessage mensaje : evento.getRecords()) {
            String contenido = mensaje.getBody();

            context.getLogger().log(
                "Mensaje recibido: " + contenido + "\n"
            );

            context.getLogger().log(
                "Orden procesada correctamente\n"
            );
        }

        return null;
    }
}