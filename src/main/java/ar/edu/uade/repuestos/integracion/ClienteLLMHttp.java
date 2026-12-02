package ar.edu.uade.repuestos.integracion;

import jakarta.enterprise.context.Dependent;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

// Cliente HTTP del modelo. La clave sale de IA_API_KEY (nunca en el repo); sin clave, falla y el gateway usa el fallback.
// IA_FORMATO elige el formato del proveedor: "anthropic" (Messages API, por defecto) u "openai" (chat completions,
// por ejemplo Groq, que tiene plan gratis). Con IA_URL apuntando al MockLLM se usa el modelo simulado (asi viene en docker)
@Dependent
public class ClienteLLMHttp implements ClienteLLM {

    static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    @Override
    public String completar(String instrucciones, String datos) {
        String clave = Config.valor("IA_API_KEY", null);
        if (clave == null) {
            throw new IllegalStateException("Falta IA_API_KEY");
        }
        boolean openai = "openai".equalsIgnoreCase(Config.valor("IA_FORMATO", "anthropic"));
        HttpRequest pedido = openai ? pedidoOpenAI(instrucciones, datos, clave) : pedidoAnthropic(instrucciones, datos, clave);
        try {
            HttpResponse<String> r = http.send(pedido, HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) {
                throw new IllegalStateException("El modelo respondio " + r.statusCode());
            }
            try (JsonReader lector = Json.createReader(new StringReader(r.body()))) {
                JsonObject json = lector.readObject();
                return openai ? textoOpenAI(json) : json.getJsonArray("content").getJsonObject(0).getString("text");
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("El modelo no respondio", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido", e);
        }
    }

    private static HttpRequest pedidoAnthropic(String instrucciones, String datos, String clave) {
        String cuerpo = Json.createObjectBuilder()
                .add("model", Config.valor("IA_MODELO", "claude-haiku-5-5"))
                .add("max_tokens", 200)
                .add("temperature", 0)
                .add("system", instrucciones)
                .add("messages", Json.createArrayBuilder().add(Json.createObjectBuilder()
                        .add("role", "user").add("content", datos)))
                .build().toString();
        return HttpRequest.newBuilder(URI.create(Config.valor("IA_URL", "https://api.anthropic.com") + "/v1/messages"))
                .timeout(TIMEOUT)
                .header("content-type", "application/json")
                .header("x-api-key", clave)
                .header("anthropic-version", "2023-06-01")
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo))
                .build();
    }

    // Un modelo que "piensa" puede gastar los tokens en el razonamiento y devolver content en null
    static String textoOpenAI(JsonObject json) {
        JsonObject eleccion = json.getJsonArray("choices").getJsonObject(0);
        JsonObject mensaje = eleccion.getJsonObject("message");
        if (mensaje == null || mensaje.isNull("content")) {
            throw new IllegalStateException("El modelo no devolvio texto (finish_reason=" + eleccion.getString("finish_reason", "?") + ")");
        }
        return mensaje.getString("content");
    }

    // Las instrucciones van como mensaje "system" y la resena como "user"; json_object obliga a responder solo el JSON
    private static HttpRequest pedidoOpenAI(String instrucciones, String datos, String clave) {
        String url = Config.valor("IA_URL", "https://openrouter.ai/api");
        var cuerpo = Json.createObjectBuilder()
                .add("model", Config.valor("IA_MODELO", "nvidia/nemotron-3.5-super-vl:free"))
                .add("max_tokens", 200)
                .add("temperature", 0)
                .add("response_format", Json.createObjectBuilder().add("type", "json_object"))
                .add("messages", Json.createArrayBuilder()
                        .add(Json.createObjectBuilder().add("role", "system").add("content", instrucciones))
                        .add(Json.createObjectBuilder().add("role", "user").add("content", datos)));
        if (url.contains("openrouter.ai")) {
            // Parametro propio de OpenRouter: sin razonamiento el modelo contesta directo el JSON y en menos tiempo
            cuerpo.add("reasoning", Json.createObjectBuilder().add("enabled", false));
        }
        return HttpRequest.newBuilder(URI.create(url + "/v1/chat/completions"))
                .timeout(TIMEOUT)
                .header("content-type", "application/json")
                .header("authorization", "Bearer " + clave)
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo.build().toString()))
                .build();
    }

    static final class Config {
        private Config() {
        }

        static String valor(String nombre, String porDefecto) {
            String v = System.getProperty(nombre);
            if (v == null || v.isBlank()) {
                v = System.getenv(nombre);
            }
            return v == null || v.isBlank() ? porDefecto : v.trim();
        }
    }
}
