package com.elyra;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;

public final class ElyraAIClient {

    public record Decision(String response, String action) {
        public Decision {
            response = response == null ? "" : response;
            action = action == null ? "NONE" : action;
        }
    }

    private static final Path CONFIG_FILE =
            Path.of("config", "elyra.properties");

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private ElyraAIClient() {}

    public static CompletableFuture<Decision> think(String observation) {
        return CompletableFuture.supplyAsync(() -> {
            Properties config = loadConfig();

            if (!Boolean.parseBoolean(config.getProperty("ai.enabled", "true"))) {
                throw new IllegalStateException(
                        "La IA de Elyra está desactivada en config/elyra.properties."
                );
            }

            String endpoint = config.getProperty("ai.url", "").trim();
            String secret = config.getProperty("ai.secret", "").trim();

            if (endpoint.isEmpty() || secret.isEmpty()
                    || secret.equals("REEMPLAZA_ESTO_POR_TU_SECRETO")) {
                throw new IllegalStateException(
                        "Faltan ai.url o ai.secret en config/elyra.properties."
                );
            }

            String body = "{\"observation\":\"" + escapeJson(observation) + "\"}";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(45))
                    .header("Authorization", "Bearer " + secret)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            body, StandardCharsets.UTF_8))
                    .build();

            try {
                HttpResponse<String> response = HTTP.send(
                        request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
                );

                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IllegalStateException(
                            "Cloudflare respondió HTTP " + response.statusCode()
                                    + ": " + response.body()
                    );
                }

                JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();

                if (!json.has("success") || !json.get("success").getAsBoolean()) {
                    String error = json.has("error")
                            ? json.get("error").getAsString()
                            : "Respuesta no válida de Cloudflare.";
                    throw new IllegalStateException(error);
                }

                if (!json.has("response") || json.get("response").isJsonNull()) {
                    throw new IllegalStateException(
                            "Cloudflare no devolvió texto en el campo response."
                    );
                }

                String responseText = json.get("response").getAsString();
                String action = json.has("action") && !json.get("action").isJsonNull()
                        ? json.get("action").getAsString().toUpperCase(java.util.Locale.ROOT)
                        : "NONE";
                if (!java.util.Set.of("NONE", "EXPLORE", "FOLLOW_NEAREST", "DEFEND",
                        "REST", "RESUME", "STOP_COMBAT").contains(action)) {
                    action = "NONE";
                }
                return new Decision(responseText, action);
            } catch (IOException e) {
                throw new IllegalStateException(
                        "No se pudo conectar con Elyra AI: " + e.getMessage(), e
                );
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(
                        "La petición a Elyra AI fue interrumpida.", e
                );
            }
        });
    }

    private static Properties loadConfig() {
        if (!Files.isRegularFile(CONFIG_FILE)) {
            try {
                Files.createDirectories(CONFIG_FILE.getParent());
                Files.writeString(CONFIG_FILE, """
                        # Configuracion de Elyra AI. Introduce el mismo secreto configurado en Cloudflare.
                        ai.enabled=true
                        ai.url=https://elyra-ai.zlycanrock.workers.dev/think
                        ai.secret=REEMPLAZA_ESTO_POR_TU_SECRETO
                        """, StandardCharsets.UTF_8);
            } catch (IOException exception) {
                throw new IllegalStateException(
                        "No se pudo crear config/elyra.properties: " + exception.getMessage(), exception
                );
            }
            throw new IllegalStateException(
                    "He creado config/elyra.properties. Introduce ai.secret y reinicia el servidor."
            );
        }

        Properties properties = new Properties();

        try (var reader = Files.newBufferedReader(CONFIG_FILE, StandardCharsets.UTF_8)) {
            properties.load(reader);
            return properties;
        } catch (IOException e) {
            throw new IllegalStateException(
                    "No se pudo leer config/elyra.properties: " + e.getMessage(), e
            );
        }
    }

    private static String escapeJson(String value) {
        StringBuilder escaped = new StringBuilder();

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);

            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }

        return escaped.toString();
    }
}
