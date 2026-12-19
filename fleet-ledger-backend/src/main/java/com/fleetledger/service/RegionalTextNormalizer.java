package com.fleetledger.service;

import com.fleetledger.model.IndianLanguage;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RegionalTextNormalizer {

    private static final Pattern NUMBER_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)");
    private static final Pattern LITERS_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:l|ltr|ltrs|liter|liters|litre|litres|लीटर)");

    private RegionalTextNormalizer() {
    }

    public static String normalizeDigitsAcrossIndianScripts(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '\u0966' && ch <= '\u096F') {        // Devanagari (Hindi / Marathi)
                sb.append((char) ('0' + (ch - '\u0966')));
            } else if (ch >= '\u09E6' && ch <= '\u09EF') { // Bengali
                sb.append((char) ('0' + (ch - '\u09E6')));
            } else if (ch >= '\u0C66' && ch <= '\u0C6F') { // Telugu
                sb.append((char) ('0' + (ch - '\u0C66')));
            } else if (ch >= '\u0BE6' && ch <= '\u0BEF') { // Tamil
                sb.append((char) ('0' + (ch - '\u0BE6')));
            } else if (ch >= '\u0AE6' && ch <= '\u0AEF') { // Gujarati
                sb.append((char) ('0' + (ch - '\u0AE6')));
            } else if (ch >= '\u0CE6' && ch <= '\u0CEF') { // Kannada
                sb.append((char) ('0' + (ch - '\u0CE6')));
            } else if (ch >= '\u0D66' && ch <= '\u0D6F') { // Malayalam
                sb.append((char) ('0' + (ch - '\u0D66')));
            } else if (ch >= '\u0A66' && ch <= '\u0A6F') { // Gurmukhi (Punjabi)
                sb.append((char) ('0' + (ch - '\u0A66')));
            } else if (ch >= '\u0B66' && ch <= '\u0B6F') { // Odia
                sb.append((char) ('0' + (ch - '\u0B66')));
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    public static String normalizeHinglishSpokenNumbers(String transcript) {
        if (transcript == null || transcript.isBlank()) {
            return "";
        }
        String s = normalizeDigitsAcrossIndianScripts(transcript.toLowerCase(Locale.ROOT));
        s = s.replaceAll("\\bdhai\\s+sau\\b", " 250 ")
                .replaceAll("\\bsaadhe\\s+teen\\s+sau\\b", " 350 ")
                .replaceAll("\\bpaanch\\s+sau\\b|\\bpanch\\s+sau\\b", " 500 ")
                .replaceAll("\\bdedh\\s+hazaar\\b|\\bdedh\\s+hajar\\b", " 1500 ")
                .replaceAll("\\bdhai\\s+hazaar\\b|\\bdhai\\s+hajar\\b", " 2500 ")
                .replaceAll("\\bdo\\s+hazaar\\b|\\bdo\\s+hajar\\b", " 2000 ")
                .replaceAll("\\bhazaar\\b|\\bhajar\\b|\\bहजार\\b", " 1000 ")
                .replaceAll("\\bsau\\b|\\bsou\\b|\\bसौ\\b", " 100 ");
        return s.replaceAll("\\s+", " ").trim();
    }

    public static BigDecimal extractFirstAmount(String normalizedText) {
        if (normalizedText == null || normalizedText.isBlank()) {
            return null;
        }
        Matcher m = NUMBER_PATTERN.matcher(normalizedText);
        while (m.find()) {
            try {
                BigDecimal val = new BigDecimal(m.group(1));
                if (val.compareTo(BigDecimal.ZERO) > 0) {
                    return val;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    public static BigDecimal extractLiters(String normalizedText) {
        if (normalizedText == null || normalizedText.isBlank()) {
            return null;
        }
        Matcher m = LITERS_PATTERN.matcher(normalizedText.toLowerCase(Locale.ROOT));
        if (m.find()) {
            try {
                return new BigDecimal(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    public static String detectCategoryFromVoice(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("diesel") || lower.contains("petrol") || lower.contains("pump")
                || lower.contains("डीजल") || lower.contains("पेट्रोल") || lower.contains("तेल")) {
            return "FUEL_BILL";
        }
        if (lower.contains("toll") || lower.contains("plaza") || lower.contains("fastag")
                || lower.contains("टोल") || lower.contains("फास्टैग")) {
            return "TOLL_RECEIPT";
        }
        if (lower.contains("puncture") || lower.contains("repair") || lower.contains("tyre")
                || lower.contains("mistri") || lower.contains("पंचर") || lower.contains("टायर")) {
            return "MAINTENANCE_BILL";
        }
        if (lower.contains("parking") || lower.contains("parchi") || lower.contains("पार्किंग")) {
            return "PARKING_RECEIPT";
        }
        return "GENERAL_EXPENSE";
    }

    public static String buildTesseractLangSpec(IndianLanguage selected) {
        if (selected == null || selected == IndianLanguage.ENGLISH) {
            return "eng";
        }
        return "eng+" + selected.getTesseractCode();
    }
}
