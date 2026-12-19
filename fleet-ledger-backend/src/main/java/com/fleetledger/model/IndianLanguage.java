package com.fleetledger.model;

import java.util.Locale;

public enum IndianLanguage {
    ENGLISH("eng", "en-IN"),
    HINDI("hin", "hi-IN"),
    BENGALI("ben", "bn-IN"),
    MARATHI("mar", "mr-IN"),
    TELUGU("tel", "te-IN"),
    TAMIL("tam", "ta-IN"),
    GUJARATI("guj", "gu-IN"),
    KANNADA("kan", "kn-IN"),
    MALAYALAM("mal", "ml-IN"),
    PUNJABI("pan", "pa-IN"),
    ODIA("ori", "or-IN");

    private final String tesseractCode;
    private final String speechLocale;

    IndianLanguage(String tesseractCode, String speechLocale) {
        this.tesseractCode = tesseractCode;
        this.speechLocale = speechLocale;
    }

    public String getTesseractCode() {
        return tesseractCode;
    }

    public String getSpeechLocale() {
        return speechLocale;
    }

    public static IndianLanguage fromCodeOrName(String input) {
        if (input == null || input.isBlank()) {
            return ENGLISH;
        }
        String normalized = input.trim().toUpperCase(Locale.ROOT);
        for (IndianLanguage lang : values()) {
            if (lang.name().equals(normalized)
                    || lang.tesseractCode.equalsIgnoreCase(normalized)
                    || lang.speechLocale.equalsIgnoreCase(normalized)) {
                return lang;
            }
        }
        return switch (normalized) {
            case "HI", "HINGLISH" -> HINDI;
            case "BN", "BANGLA" -> BENGALI;
            case "MR" -> MARATHI;
            case "TE" -> TELUGU;
            case "TA" -> TAMIL;
            case "GU" -> GUJARATI;
            case "KN" -> KANNADA;
            case "ML" -> MALAYALAM;
            case "PA" -> PUNJABI;
            case "OR" -> ODIA;
            default -> ENGLISH;
        };
    }
}
