#!/usr/bin/env bash
# Muestra lo que hay en la DLQ y lo vuelve a mandar al topico de devoluciones.
# Usar despues de arreglar la causa (por ejemplo, Mercado Pago de nuevo en normal).
# Los consumidores son idempotentes: stock y aviso no se repiten aunque el mensaje les llegue otra vez.
set -euo pipefail
J="${ARTEMIS_JOLOKIA:-http://localhost:8161/console/jolokia}"
USUARIO="${ARTEMIS_USUARIO:-artemis}"
CLAVE="${ARTEMIS_CLAVE:-artemis}"
COLA='org.apache.activemq.artemis:broker=\"0.0.0.0\",component=addresses,address=\"DLQ\",subcomponent=queues,routing-type=\"multicast\",queue=\"DLQ.jms.topic.topico.devoluciones\"'

llamar() {
  curl -s --noproxy '*' -u "$USUARIO:$CLAVE" -H 'Origin: http://localhost' -H 'Content-Type: application/json' -d "$1" "$J"
}

echo "Mensajes en la DLQ:"
llamar "{\"type\":\"read\",\"mbean\":\"$COLA\",\"attribute\":\"MessageCount\"}" | python3 -c 'import json,sys; print(" ", json.load(sys.stdin).get("value"))'
echo "Reprocesando..."
llamar "{\"type\":\"exec\",\"mbean\":\"$COLA\",\"operation\":\"retryMessages()\"}" | python3 -c 'import json,sys; print("  reenviados:", json.load(sys.stdin).get("value"))'
