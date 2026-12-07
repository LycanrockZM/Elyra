package com.elyra;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Persistent world knowledge: visited chunk regions and important milestones.
 * This is intentionally separate from conversational memory.
 */
public final class ElyraWorldMemoryStore {
    private static final Path FILE = Path.of("config", "elyra-world-memory.json");
    private static final int MAX_VISITED_AREAS = 120;
    private static final int MAX_MILESTONES = 60;

    private static final JsonArray visitedAreas = new JsonArray();
    private static final JsonArray milestones = new JsonArray();
    private static boolean loaded;

    private ElyraWorldMemoryStore() {}

    public static synchronized void recordVisit(String dimension, int chunkX, int chunkZ) {
        loadIfNeeded();
        String entry = dimension + " | sector " + chunkX + ", " + chunkZ;
        if (contains(visitedAreas, entry)) return;
        visitedAreas.add(entry);
        trim(visitedAreas, MAX_VISITED_AREAS);
        save();
    }

    public static synchronized void recordMilestone(String description) {
        if (description == null || description.isBlank()) return;
        loadIfNeeded();
        String entry = description.trim();
        if (milestones.size() > 0
                && milestones.get(milestones.size() - 1).getAsString().equals(entry)) return;
        milestones.add(entry);
        trim(milestones, MAX_MILESTONES);
        save();
    }

    public static synchronized String summary() {
        loadIfNeeded();
        StringBuilder result = new StringBuilder();
        result.append("Zonas recordadas: ").append(visitedAreas.size()).append(".");
        int visitStart = Math.max(0, visitedAreas.size() - 6);
        if (visitStart < visitedAreas.size()) {
            result.append(" Zonas recientes: ");
            for (int i = visitStart; i < visitedAreas.size(); i++) {
                if (i > visitStart) result.append("; ");
                result.append(visitedAreas.get(i).getAsString());
            }
        }

        int milestoneStart = Math.max(0, milestones.size() - 6);
        if (milestoneStart < milestones.size()) {
            result.append(" Hitos: ");
            for (int i = milestoneStart; i < milestones.size(); i++) {
                if (i > milestoneStart) result.append("; ");
                result.append(milestones.get(i).getAsString());
            }
        }
        return result.toString();
    }

    private static void loadIfNeeded() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(FILE)) return;

        try {
            JsonElement parsed = JsonParser.parseString(
                    Files.readString(FILE, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) return;
            JsonObject root = parsed.getAsJsonObject();
            copyStrings(root.getAsJsonArray("visitedAreas"), visitedAreas);
            copyStrings(root.getAsJsonArray("milestones"), milestones);
            trim(visitedAreas, MAX_VISITED_AREAS);
            trim(milestones, MAX_MILESTONES);
        } catch (Exception exception) {
            System.err.println("[Elyra] No se pudo cargar su memoria del mundo: "
                    + exception.getMessage());
        }
    }

    private static void copyStrings(JsonArray source, JsonArray destination) {
        if (source == null) return;
        for (JsonElement element : source) {
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                destination.add(element.getAsString());
            }
        }
    }

    private static boolean contains(JsonArray array, String value) {
        for (JsonElement element : array) {
            if (element.isJsonPrimitive() && value.equals(element.getAsString())) return true;
        }
        return false;
    }

    private static void trim(JsonArray array, int maximum) {
        while (array.size() > maximum) array.remove(0);
    }

    private static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            JsonObject root = new JsonObject();
            root.add("visitedAreas", visitedAreas);
            root.add("milestones", milestones);
            Files.writeString(FILE, root.toString(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            System.err.println("[Elyra] No se pudo guardar su memoria del mundo: "
                    + exception.getMessage());
        }
    }
}
