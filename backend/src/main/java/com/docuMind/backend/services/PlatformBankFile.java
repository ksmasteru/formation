package com.docuMind.backend.services;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import com.docuMind.backend.model.enums.Branch;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// A file of the platform's bank (docs/DESIGN.md D-66), pure and testable: a JSON array of
//
//   { "id": 2, "theme": "specialty", "source": "EAP … page 1 (Q1–8)", "question": "Un patient …",
//     "options": { "A": "…", "B": "…", "C": "…", "D": "…" }, "answer": "AC" }
//
// "theme" (or "branch") is the branch: "commun", or "specialty" / "spécialité". The options are an
// object by letter (put in letter order) or an array, 2 to 6. "answer" (or "answers", "correct") is
// optional: "AC", "a, c" or ["A", "C"]. A question already in the file (same wording) is counted once;
// a row that can't be read is skipped with its reason, the others are kept.
public final class PlatformBankFile {

    private PlatformBankFile() {}

    public record Row(Branch branch, String source, String stem, List<String> options, String correct, String wording) {}

    public record Parsed(List<Row> rows, int duplicates, List<String> skipped) {}

    static final int MAX_SOURCE = 300;

    public static Parsed parse(byte[] json, ObjectMapper mapper) throws IOException {
        JsonNode root = mapper.readTree(json);
        if (root == null || !root.isArray())
            throw new IOException("Le fichier doit être une liste JSON de questions.");
        Map<String, Row> rows = new LinkedHashMap<>();
        List<String> skipped = new ArrayList<>();
        int duplicates = 0, index = 0;
        for (JsonNode node : root) {
            index++;
            String name = "Question " + (node.hasNonNull("id") ? node.get("id").asText() : "n° " + index);
            try {
                Row row = row(node);
                if (rows.putIfAbsent(row.wording(), row) != null)
                    duplicates++;
            } catch (IllegalArgumentException e) {
                skipped.add(name + " : " + e.getMessage());
            }
        }
        return new Parsed(List.copyOf(rows.values()), duplicates, skipped);
    }

    static Row row(JsonNode node) {
        if (!node.isObject())
            throw new IllegalArgumentException("ce n'est pas un objet.");
        Branch branch = branch(text(node, "theme", "branch"));
        String stem = text(node, "question", "stem");
        if (stem == null)
            throw new IllegalArgumentException("pas de texte de question.");
        List<String> options = options(node.get("options"));
        String source = text(node, "source");
        if (source != null && source.length() > MAX_SOURCE)
            source = source.substring(0, MAX_SOURCE).strip();
        String correct = correct(first(node, "answer", "answers", "correct"), options.size());
        return new Row(branch, source, stem, options, correct, hash(QcmText.wording(null, stem, options)));
    }

    static Branch branch(String s) {
        if (s == null)
            throw new IllegalArgumentException("branche manquante (« commun » ou « specialty »).");
        String b = java.text.Normalizer.normalize(s.strip().toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "");
        return switch (b) {
            case "commun", "common" -> Branch.COMMUN;
            case "specialty", "specialite", "speciality" -> Branch.SPECIALITE;
            default -> throw new IllegalArgumentException("branche inconnue « " + s + " » (« commun » ou « specialty »).");
        };
    }

    private static List<String> options(JsonNode node) {
        List<String> options = new ArrayList<>();
        if (node != null && node.isObject()) {
            Map<String, String> byLetter = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Iterator<Map.Entry<String, JsonNode>> it = node.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                byLetter.put(e.getKey().strip(), e.getValue().asText());
            }
            options.addAll(byLetter.values());
        } else if (node != null && node.isArray()) {
            node.forEach(o -> options.add(o.asText()));
        }
        List<String> kept = options.stream().map(String::strip).toList();
        if (kept.size() < 2 || kept.size() > 6)
            throw new IllegalArgumentException("il faut de 2 à 6 options.");
        if (kept.stream().anyMatch(String::isEmpty))
            throw new IllegalArgumentException("une option est vide.");
        return kept;
    }

    // sorted letters ("AC"), null when not given; letters past the options are refused
    static String correct(JsonNode node, int optionCount) {
        if (node == null || node.isNull())
            return null;
        StringBuilder raw = new StringBuilder();
        if (node.isArray())
            node.forEach(n -> raw.append(n.asText()).append(' '));
        else
            raw.append(node.asText());
        TreeSet<Character> letters = new TreeSet<>();
        for (String part : raw.toString().toUpperCase(Locale.ROOT).split("[\\s,;/+&-]+|(?<=[A-Z])(?=[A-Z])")) {
            if (part.isEmpty())
                continue;
            if (part.length() != 1 || part.charAt(0) < 'A' || part.charAt(0) >= 'A' + optionCount)
                throw new IllegalArgumentException("réponse « " + raw.toString().strip() + " » illisible ou hors des options.");
            letters.add(part.charAt(0));
        }
        if (letters.isEmpty())
            return null;
        StringBuilder out = new StringBuilder();
        letters.forEach(out::append);
        return out.toString();
    }

    private static String text(JsonNode node, String... names) {
        JsonNode n = first(node, names);
        if (n == null || n.isNull() || n.isContainerNode())
            return null;
        String s = n.asText().strip();
        return s.isEmpty() ? null : s;
    }

    private static JsonNode first(JsonNode node, String... names) {
        for (String name : names)
            if (node.has(name))
                return node.get(name);
        return null;
    }

    static String hash(String wording) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(wording.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
