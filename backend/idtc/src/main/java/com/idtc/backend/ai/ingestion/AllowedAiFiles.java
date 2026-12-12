package com.idtc.backend.ai.ingestion;

import java.util.Locale;

public final class AllowedAiFiles {

    private AllowedAiFiles() {}

    public static boolean source(String name, String mime) {
        String extension = extension(name);
        return switch (extension) {
            case "pdf" -> "application/pdf".equals(mime);
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(
                mime
            );
            case "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation".equals(
                mime
            );
            case "txt", "md" -> "text/plain".equals(mime) || "text/markdown".equals(mime);
            default -> false;
        };
    }

    public static boolean chat(String name, String mime) {
        if (source(name, mime) && !"pptx".equals(extension(name))) {
            return true;
        }
        return switch (extension(name)) {
            case "png" -> "image/png".equals(mime);
            case "jpg", "jpeg" -> "image/jpeg".equals(mime);
            default -> false;
        };
    }

    private static String extension(String name) {
        if (name == null) {
            return "";
        }
        int separator = name.lastIndexOf('.');
        if (separator < 0) {
            return "";
        } else {
            return name.substring(separator + 1).toLowerCase(Locale.ROOT);
        }
    }
}
