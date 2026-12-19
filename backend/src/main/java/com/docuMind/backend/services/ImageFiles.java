package com.docuMind.backend.services;

import java.nio.charset.StandardCharsets;

// A photo recognised by its bytes, not by the type the browser sent (D-70): the formats the vision
// model takes. An iPhone's HEIC is recognised only to say what to do.
final class ImageFiles {

    private ImageFiles() {}

    // image/jpeg, image/png or image/webp; null for anything else
    static String typeOf(byte[] b) {
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF)
            return "image/jpeg";
        if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G')
            return "image/png";
        if (b.length > 12 && ascii(b, 0, 4).equals("RIFF") && ascii(b, 8, 4).equals("WEBP"))
            return "image/webp";
        return null;
    }

    static boolean isHeic(byte[] b) {
        if (b.length < 12 || !ascii(b, 4, 4).equals("ftyp"))
            return false;
        String brand = ascii(b, 8, 4);
        return brand.startsWith("hei") || brand.startsWith("hev") || brand.equals("mif1") || brand.equals("msf1");
    }

    static String extension(String type) {
        return switch (type) {
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> ".jpg";
        };
    }

    private static String ascii(byte[] b, int from, int length) {
        return new String(b, from, length, StandardCharsets.US_ASCII);
    }
}
