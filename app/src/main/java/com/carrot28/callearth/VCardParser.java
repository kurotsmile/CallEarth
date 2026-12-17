package com.carrot28.callearth;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class VCardParser {
    private VCardParser() {}

    static final class Contact {
        private final Map<String, List<String>> properties;

        Contact(Map<String, List<String>> properties) {
            this.properties = properties;
        }

        String name() {
            String formatted = first("FN");
            if (!formatted.isEmpty()) return formatted;
            List<String> parts = values("N");
            return parts.isEmpty() ? "" : parts.get(0);
        }

        String first(String key) {
            List<String> values = values(key);
            return values.isEmpty() ? "" : values.get(0);
        }

        List<String> values(String key) {
            List<String> values = properties.get(key);
            return values == null ? Collections.emptyList() : values;
        }

        boolean isEmpty() {
            return properties.isEmpty();
        }
    }

    static List<Contact> parse(byte[] bytes) throws CharacterCodingException {
        String text = decodeFile(bytes);
        List<String> lines = unfold(text);
        List<Contact> contacts = new ArrayList<>();
        LinkedHashMap<String, List<String>> current = null;

        for (String line : lines) {
            if ("BEGIN:VCARD".equalsIgnoreCase(line.trim())) {
                current = new LinkedHashMap<>();
                continue;
            }
            if ("END:VCARD".equalsIgnoreCase(line.trim())) {
                if (current != null) {
                    Contact contact = new Contact(current);
                    if (!contact.isEmpty()) contacts.add(contact);
                }
                current = null;
                continue;
            }
            if (current == null) continue;
            int colon = firstUnescaped(line, ':');
            if (colon <= 0) continue;

            String declaration = line.substring(0, colon);
            String rawValue = line.substring(colon + 1);
            String rawName = declaration.split(";", 2)[0];
            int groupSeparator = rawName.lastIndexOf('.');
            String name = (groupSeparator >= 0 ? rawName.substring(groupSeparator + 1) : rawName)
                    .toUpperCase(Locale.ROOT);
            if (name.isEmpty() || "VERSION".equals(name) || "PHOTO".equals(name)
                    || "LOGO".equals(name) || "SOUND".equals(name)) continue;

            String decoded = decodeProperty(declaration, rawValue);
            String value = normalize(name, decoded);
            if (!value.isEmpty()) {
                List<String> values = current.get(name);
                if (values == null) {
                    values = new ArrayList<>();
                    current.put(name, values);
                }
                values.add(value);
            }
        }
        return contacts;
    }

    private static String decodeFile(byte[] bytes) throws CharacterCodingException {
        if (bytes.length >= 2 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xfe) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xff) == 0xfe && (bytes[1] & 0xff) == 0xff) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        int offset = bytes.length >= 3 && (bytes[0] & 0xff) == 0xef
                && (bytes[1] & 0xff) == 0xbb && (bytes[2] & 0xff) == 0xbf ? 3 : 0;
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString();
        } catch (CharacterCodingException error) {
            return Charset.forName("windows-1252").newDecoder()
                    .decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString();
        }
    }

    private static List<String> unfold(String text) {
        String[] physicalLines = text.split("\\r\\n|\\n|\\r", -1);
        List<String> logicalLines = new ArrayList<>();
        StringBuilder current = null;
        for (String line : physicalLines) {
            boolean folded = !line.isEmpty() && (line.charAt(0) == ' ' || line.charAt(0) == '\t');
            boolean quotedPrintableContinuation = current != null && current.length() > 0
                    && current.charAt(current.length() - 1) == '='
                    && current.toString().toUpperCase(Locale.ROOT).contains("ENCODING=QUOTED-PRINTABLE");
            if (current != null && (folded || quotedPrintableContinuation)) {
                if (quotedPrintableContinuation) current.setLength(current.length() - 1);
                current.append(folded ? line.substring(1) : line);
            } else {
                if (current != null) logicalLines.add(current.toString());
                current = new StringBuilder(line);
            }
        }
        if (current != null) logicalLines.add(current.toString());
        return logicalLines;
    }

    private static String decodeProperty(String declaration, String value) {
        String upper = declaration.toUpperCase(Locale.ROOT);
        if (!upper.contains("ENCODING=QUOTED-PRINTABLE")) return value;
        String charsetName = parameter(declaration, "CHARSET");
        Charset charset;
        try {
            charset = charsetName.isEmpty() ? StandardCharsets.UTF_8 : Charset.forName(charsetName);
        } catch (Exception ignored) {
            charset = StandardCharsets.UTF_8;
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream(value.length());
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == '=' && i + 2 < value.length()) {
                int high = Character.digit(value.charAt(i + 1), 16);
                int low = Character.digit(value.charAt(i + 2), 16);
                if (high >= 0 && low >= 0) {
                    output.write((high << 4) + low);
                    i += 2;
                    continue;
                }
            }
            byte[] encoded = String.valueOf(character).getBytes(charset);
            output.write(encoded, 0, encoded.length);
        }
        return new String(output.toByteArray(), charset);
    }

    private static String parameter(String declaration, String wantedName) {
        String[] parameters = declaration.split(";");
        for (int i = 1; i < parameters.length; i++) {
            int equals = parameters[i].indexOf('=');
            if (equals <= 0 || !wantedName.equalsIgnoreCase(parameters[i].substring(0, equals))) continue;
            return parameters[i].substring(equals + 1).replace("\"", "").trim();
        }
        return "";
    }

    private static String normalize(String name, String rawValue) {
        if ("N".equals(name)) {
            List<String> parts = splitEscaped(rawValue, ';');
            List<String> ordered = new ArrayList<>();
            addIfPresent(ordered, part(parts, 3));
            addIfPresent(ordered, part(parts, 1));
            addIfPresent(ordered, part(parts, 2));
            addIfPresent(ordered, part(parts, 0));
            addIfPresent(ordered, part(parts, 4));
            return join(ordered, " ");
        }
        if ("ADR".equals(name)) {
            List<String> components = splitEscaped(rawValue, ';');
            List<String> visible = new ArrayList<>();
            for (int i = 2; i < components.size(); i++) addIfPresent(visible, components.get(i));
            return join(visible, ", ");
        }
        if ("ORG".equals(name)) {
            return join(splitEscaped(rawValue, ';'), " · ");
        }
        String value = unescape(rawValue).trim();
        if ("TEL".equals(name) && value.regionMatches(true, 0, "tel:", 0, 4)) {
            return value.substring(4);
        }
        return value;
    }

    private static List<String> splitEscaped(String value, char separator) {
        List<String> parts = new ArrayList<>();
        StringBuilder part = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == separator && !escaped) {
                parts.add(unescape(part.toString()).trim());
                part.setLength(0);
            } else {
                part.append(character);
            }
            escaped = character == '\\' && !escaped;
            if (character != '\\') escaped = false;
        }
        parts.add(unescape(part.toString()).trim());
        return parts;
    }

    private static String unescape(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == '\\' && i + 1 < value.length()) {
                char next = value.charAt(++i);
                result.append(next == 'n' || next == 'N' ? '\n' : next);
            } else {
                result.append(character);
            }
        }
        return result.toString();
    }

    private static int firstUnescaped(String value, char wanted) {
        boolean escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == wanted && !escaped) return i;
            escaped = character == '\\' && !escaped;
            if (character != '\\') escaped = false;
        }
        return -1;
    }

    private static void addIfPresent(List<String> values, String value) {
        String clean = value.trim();
        if (!clean.isEmpty()) values.add(clean);
    }

    private static String part(List<String> parts, int index) {
        return index < parts.size() ? parts.get(index) : "";
    }

    private static String join(List<String> values, String separator) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (value == null || value.trim().isEmpty()) continue;
            if (result.length() > 0) result.append(separator);
            result.append(value.trim());
        }
        return result.toString();
    }
}
