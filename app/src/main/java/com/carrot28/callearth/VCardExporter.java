package com.carrot28.callearth;

import java.util.Locale;

final class VCardExporter {
    private VCardExporter() {}

    static String create(String name, String phone, String email, String address,
                         String organization, String birthday) {
        String safeName = clean(name);
        StringBuilder card = new StringBuilder();
        card.append("BEGIN:VCARD\r\n");
        card.append("VERSION:3.0\r\n");
        card.append("FN:").append(escape(safeName)).append("\r\n");
        card.append("N:").append(escape(safeName)).append(";;;;\r\n");
        appendLines(card, "TEL", phone);
        appendLines(card, "EMAIL", email);
        appendLines(card, "ADR:;;", address, ";;;;", true);
        if (!clean(organization).isEmpty()) {
            card.append("ORG:").append(escape(organization)).append("\r\n");
        }
        if (!clean(birthday).isEmpty()) {
            card.append("BDAY:").append(escape(birthday)).append("\r\n");
        }
        card.append("END:VCARD\r\n");
        return card.toString();
    }

    static String fileName(String name) {
        String base = clean(name).replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]", "_").trim();
        if (base.isEmpty()) base = "contact";
        if (base.length() > 80) base = base.substring(0, 80).trim();
        return base.toLowerCase(Locale.ROOT).endsWith(".vcf") ? base : base + ".vcf";
    }

    private static void appendLines(StringBuilder card, String property, String value) {
        appendLines(card, property + ":", value, "", false);
    }

    private static void appendLines(StringBuilder card, String prefix, String value,
                                    String suffix, boolean address) {
        String cleaned = clean(value);
        if (cleaned.isEmpty()) return;
        for (String item : cleaned.split("\\R")) {
            String trimmed = item.trim();
            if (trimmed.isEmpty()) continue;
            card.append(prefix).append(escape(trimmed));
            if (address) card.append(suffix);
            card.append("\r\n");
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String escape(String value) {
        return clean(value)
                .replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace("\r\n", "\\n")
                .replace("\r", "\\n")
                .replace("\n", "\\n");
    }
}
