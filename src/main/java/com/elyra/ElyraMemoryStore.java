package com.elyra;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Small persistent conversation memory shared across server restarts. */
public final class ElyraMemoryStore {
    private static final Path FILE = Path.of("config", "elyra-memory.json");
    private static final int MAX_ENTRIES = 40;

    private ElyraMemoryStore() {}

    public static List<String> load() {
        if (!Files.isRegularFile(FILE)) return List.of();
        try {
            JsonElement root = JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8));
            if (!root.isJsonArray()) return List.of();
            List<String> entries = new ArrayList<>();
            for (JsonElement element : root.getAsJsonArray()) {
                if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                    entries.add(element.getAsString());
                }
            }
            int start = Math.max(0, entries.size() - MAX_ENTRIES);
            return new ArrayList<>(entries.subList(start, entries.size()));
        } catch (Exception exception) {
            System.err.println("[Elyra] No se pudo cargar su memoria: " + exception.getMessage());
            return List.of();
        }
    }

    public static void save(List<String> entries) {
        try {
            Files.createDirectories(FILE.getParent());
            JsonArray array = new JsonArray();
            int start = Math.max(0, entries.size() - MAX_ENTRIES);
            for (int i = start; i < entries.size(); i++) array.add(entries.get(i));
            Files.writeString(FILE, array.toString(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            System.err.println("[Elyra] No se pudo guardar su memoria: " + exception.getMessage());
        }
    }
}
