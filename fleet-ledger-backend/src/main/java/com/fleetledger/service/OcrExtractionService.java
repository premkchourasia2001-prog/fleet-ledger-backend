package com.fleetledger.service;

import com.fleetledger.model.IndianLanguage;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class OcrExtractionService {

    private static final String DEFAULT_OCR_URL = "http://127.0.0.1:8001";

    private static final Pattern ID_LABEL = Pattern.compile(
            "(?i)(ticket\\s*(?:no|num|#)?|trans(?:action)?\\s*id|txn\\s*id|utr|rrn|invoice\\s*(?:no|id)?|receipt\\s*(?:no|id)?|bill\\s*(?:no|id)?)"
    );
    private static final Pattern ID_TOKEN = Pattern.compile("([A-Z0-9][A-Z0-9\\-_/]{4,26})");
    private static final Pattern STANDALONE_TXN_ID = Pattern.compile("(?m)^[:\\s]*([0-9]{12,20})\\s*$");
    private static final Pattern VEHICLE_PLATE = Pattern.compile("\\b([A-Z]{2}\\s*\\d{1,2}\\s*[A-Z]{1,3}\\s*\\d{3,4})\\b");
    private static final Pattern DATE_TIME = Pattern.compile(
            "\\b(\\d{4}[-/]\\d{2}[-/]\\d{2}|\\d{1,2}[-/]\\d{1,2}[-/]\\d{2,4})(?:[\\sT]+(\\d{1,2}[:.]\\d{2}(?:[:.]\\d{2})?(?:\\s?[AP]M)?))?\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern CURRENCY_NUM = Pattern.compile(
            "(?i)(?:₹|rs\\.?|inr)\\s*(\\d{1,6}(?:,\\d{3})*(?:\\.\\d{1,2})?)|(\\d{1,6}(?:,\\d{3})*(?:\\.\\d{1,2})?)\\s*(?:₹|rs\\.?|inr)"
    );
    private static final Pattern FARE_LABELED = Pattern.compile(
            "(?i)\\b(?:fare|fee|toll\\s*fee)(?:\\s*\\([^)]*\\))?\\s*[:\\-]?\\s*(?:₹|rs\\.?|inr)?\\s*(\\d{1,6}(?:,\\d{3})*(?:\\.\\d{1,2})?)"
    );
    private static final Pattern PENALTY_LABELED = Pattern.compile(
            "(?i)penalty\\s*(?:fare)?\\s*[:\\-]?\\s*(?:₹|rs\\.?|inr)?\\s*(\\d{1,6}(?:,\\d{3})*(?:\\.\\d{1,2})?)"
    );
    private static final Pattern TOTAL_LABELED = Pattern.compile(
            "(?i)(?:total\\s*amount(?:\\s*paid)?|grand\\s*total|net\\s*amount|amount\\s*paid)\\s*[:\\-]?\\s*(?:₹|rs\\.?|inr)?\\s*(\\d{1,6}(?:,\\d{3})*(?:\\.\\d{1,2})?)"
    );
    private static final Pattern ODOMETER_LABELED = Pattern.compile(
            "(?i)\\b(?:odometer|odo|reading|km\\s*reading|meter\\s*reading)\\b[^\\d]{0,12}(\\d{3,7})\\s*(?:km)?\\b"
    );
    private static final Pattern PHONE_10 = Pattern.compile("\\b[6-9]\\d{9}\\b");

    private final RestClient restClient;
    private final String resolvedServiceUrl;

    public OcrExtractionService(
            @Value("${app.ocr.service-url:}") String configuredUrl,
            @Value("${app.ocr.timeout-seconds:60}") int timeoutSeconds) {
        this.resolvedServiceUrl = resolveServiceUrl(configuredUrl);
        int effectiveTimeout = Math.max(timeoutSeconds, 5);

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(effectiveTimeout));
        factory.setChunkSize(0);

        this.restClient = RestClient.builder()
                .baseUrl(this.resolvedServiceUrl)
                .requestFactory(factory)
                .defaultStatusHandler(HttpStatusCode::isError, (req, res) -> {
                    String errBody = "";
                    try {
                        errBody = new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8);
                    } catch (IOException ignored) {
                    }
                    throw new OcrSidecarException(
                            "OCR sidecar returned HTTP " + res.getStatusCode().value() + ": " + errBody
                    );
                })
                .build();

        log.info("OcrExtractionService initialized with sidecar URL: {} (timeout={}s)",
                this.resolvedServiceUrl, effectiveTimeout);
    }

    public OcrResult processReceipt(MultipartFile file, IndianLanguage language) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded receipt file is empty");
        }

        try {
            byte[] bytes = file.getBytes();
            String filename = (file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank())
                    ? file.getOriginalFilename()
                    : "receipt.png";

            MediaType partMediaType = MediaType.APPLICATION_OCTET_STREAM;
            if (file.getContentType() != null && !file.getContentType().isBlank()) {
                try {
                    partMediaType = MediaType.parseMediaType(file.getContentType());
                } catch (IllegalArgumentException ignored) {
                }
            }

            ByteArrayResource resource = new ByteArrayResource(bytes) {
                @Override
                public String getFilename() {
                    return filename;
                }
            };

            HttpHeaders fileHeaders = new HttpHeaders();
            fileHeaders.setContentType(partMediaType);
            fileHeaders.setContentDispositionFormData("file", filename);
            HttpEntity<ByteArrayResource> filePart = new HttpEntity<>(resource, fileHeaders);

            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", filePart);
            if (language != null) {
                body.add("language", language.name());
            }

            SidecarResponse response = restClient.post()
                    .uri("/ocr")
                    .body(body)
                    .retrieve()
                    .body(SidecarResponse.class);

            return parseResponse(response, language);
        } catch (IOException e) {
            throw new OcrSidecarException("Failed to read uploaded receipt file", e);
        } catch (RuntimeException e) {
            log.error("OCR sidecar request failed against {} ({})",
                    resolvedServiceUrl, e.getClass().getSimpleName(), e);
            throw e;
        }
    }

    private OcrResult parseResponse(SidecarResponse resp, IndianLanguage language) {
        OcrResult out = new OcrResult();
        out.setLanguageSpecUsed(language != null ? language.name() : "AUTO");
        out.setNeedsManualReview(true);

        if (resp == null || resp.getLines() == null || resp.getLines().isEmpty()) {
            out.setConfidence("LOW");
            String fallbackRaw = (resp != null && resp.getRawText() != null)
                    ? normalizePunctuation(resp.getRawText()).trim()
                    : "";
            out.setRawText(fallbackRaw);
            if (!fallbackRaw.isBlank()) {
                applyFallbackTextExtraction(out, fallbackRaw);
            }
            return out;
        }

        List<OcrLine> lines = resp.getLines();
        double avgScore = lines.stream()
                .mapToDouble(l -> clampScore(l.getScore()))
                .average()
                .orElse(0.0);

        BigDecimal total = null;
        BigDecimal fee = null;
        BigDecimal penalty = null;
        StringBuilder rawBuilder = new StringBuilder();

        for (OcrLine line : lines) {
            String rawLine = line.getText() != null ? line.getText().trim() : "";
            if (rawLine.isEmpty()) continue;

            String norm = normalizeOcrLine(safeNormalizeDigits(rawLine));
            rawBuilder.append(norm).append('\n');
            String lower = norm.toLowerCase(Locale.ROOT);

            boolean contact = lower.contains("mobile") || lower.contains("helpline")
                    || lower.contains("ambulance") || lower.contains("patrol")
                    || PHONE_10.matcher(norm.replaceAll("\\s+", "")).find();

            if (!contact && out.getTransactionId() == null && ID_LABEL.matcher(norm).find()) {
                out.setTransactionId(findIdOnBand(lines, line));
            }

            if (out.getVehicleNumber() == null) {
                Matcher vm = VEHICLE_PLATE.matcher(norm.toUpperCase(Locale.ROOT));
                if (vm.find()) {
                    out.setVehicleNumber(vm.group(1).replaceAll("\\s+", ""));
                }
            }

            if (out.getExtractedOdometer() == null) {
                Matcher om = ODOMETER_LABELED.matcher(norm);
                if (om.find()) {
                    out.setExtractedOdometer(Long.parseLong(om.group(1)));
                }
            }

            if (out.getExtractedDate() == null && !lower.contains("valid till")) {
                Matcher dm = DATE_TIME.matcher(norm);
                if (dm.find()) {
                    out.setExtractedDate(normalizeDate(dm.group(1)));
                    if (dm.group(2) != null) {
                        out.setExtractedTime(dm.group(2).replace('.', ':').trim());
                    }
                }
            }

            boolean overloadLine = lower.contains("overload") || lower.contains("overloaded");
            boolean weightLine = lower.contains("weight") || lower.contains("kg");
            if (!contact && !lower.contains("ticket") && !overloadLine && !weightLine) {
                BigDecimal fareMatch = extractDecimal(FARE_LABELED, norm);
                if (fareMatch != null && fee == null) {
                    fee = fareMatch;
                }

                BigDecimal penaltyMatch = extractDecimal(PENALTY_LABELED, norm);
                if (penaltyMatch != null && penalty == null) {
                    penalty = penaltyMatch;
                }

                BigDecimal totalMatch = extractDecimal(TOTAL_LABELED, norm);
                if (totalMatch != null) {
                    total = totalMatch;
                }

                BigDecimal amt = extractAmountFromLineOrBand(lines, line, norm);
                if (amt != null) {
                    if (lower.contains("total amount") || lower.contains("grand total") || lower.contains("payable")) {
                        total = amt;
                    } else if (lower.contains("penalty") || lower.contains("fine")) {
                        if (penalty == null) penalty = amt;
                    } else if (lower.contains("fee") || lower.contains("fare") || lower.contains("toll")) {
                        if (fee == null) fee = amt;
                    }
                }
            }
        }

        String rawText = rawBuilder.toString().trim();
        if (rawText.isBlank() && resp.getRawText() != null) {
            rawText = normalizePunctuation(resp.getRawText()).trim();
        }
        out.setRawText(rawText);

        if (out.getTransactionId() == null) {
            Matcher txnFallback = STANDALONE_TXN_ID.matcher(rawText);
            if (txnFallback.find()) {
                out.setTransactionId(txnFallback.group(1).trim());
            }
        }

        out.setFareAmount(fee);
        out.setPenaltyAmount(penalty);

        if (total != null) {
            out.setExtractedAmount(total);
        } else if (fee != null && penalty != null) {
            out.setExtractedAmount(fee.add(penalty));
        } else if (fee != null) {
            out.setExtractedAmount(fee);
        }

        out.setDetectedCategory(inferCategory(out.getRawText()));
        out.setNeedsManualReview(true);
        out.setConfidence(
                avgScore >= 0.85 && out.getExtractedAmount() != null ? "HIGH"
                        : (out.getExtractedAmount() != null ? "MEDIUM" : "LOW")
        );
        return out;
    }

    private void applyFallbackTextExtraction(OcrResult out, String rawText) {
        Matcher vm = VEHICLE_PLATE.matcher(rawText.toUpperCase(Locale.ROOT));
        if (vm.find()) {
            out.setVehicleNumber(vm.group(1).replaceAll("\\s+", ""));
        }
        Matcher om = ODOMETER_LABELED.matcher(rawText);
        if (om.find()) {
            out.setExtractedOdometer(Long.parseLong(om.group(1)));
        }
        BigDecimal total = extractDecimal(TOTAL_LABELED, rawText);
        if (total == null) {
            total = extractDecimal(FARE_LABELED, rawText);
        }
        if (total == null) {
            total = matchCurrency(rawText);
        }
        out.setExtractedAmount(total);
        out.setDetectedCategory(inferCategory(rawText));
        out.setConfidence(total != null ? "MEDIUM" : "LOW");
        out.setNeedsManualReview(true);
    }

    private String findIdOnBand(List<OcrLine> lines, OcrLine labelLine) {
        double tol = Math.max(18.0, labelLine.getH() * 0.9);
        List<String> candidates = new ArrayList<>();
        candidates.add(ID_LABEL.matcher(labelLine.getText() != null ? labelLine.getText() : "").replaceFirst(" "));
        for (OcrLine other : lines) {
            if (other == labelLine || other.getText() == null) continue;
            if (Math.abs(other.getY() - labelLine.getY()) <= tol && other.getX() >= labelLine.getX() - 10) {
                candidates.add(other.getText());
            }
        }
        for (String c : candidates) {
            String up = normalizeOcrLine(safeNormalizeDigits(c)).toUpperCase(Locale.ROOT);
            Matcher m = ID_TOKEN.matcher(up);
            while (m.find()) {
                String tok = m.group(1).replaceAll("^[:\\-#\\s]+", "");
                if (tok.matches("\\d{5,20}") || tok.chars().filter(Character::isDigit).count() >= 5) {
                    return tok;
                }
            }
        }
        return null;
    }

    private BigDecimal extractAmountFromLineOrBand(List<OcrLine> lines, OcrLine line, String norm) {
        BigDecimal direct = matchCurrency(norm);
        if (direct != null) return direct;

        double tol = Math.max(18.0, line.getH() * 0.9);
        for (OcrLine other : lines) {
            if (other == line || other.getText() == null) continue;
            if (Math.abs(other.getY() - line.getY()) <= tol && other.getX() >= line.getX() - 10) {
                String otherNorm = normalizeOcrLine(safeNormalizeDigits(other.getText())).trim();
                String otherLower = otherNorm.toLowerCase(Locale.ROOT);
                if (otherLower.contains("kg") || otherLower.contains("overload")) continue;
                String digitsOnly = otherNorm.replaceAll("\\s+", "");
                if (PHONE_10.matcher(digitsOnly).matches()) continue;
                BigDecimal bandAmt = matchCurrency(otherNorm);
                if (bandAmt != null) return bandAmt;
                String cleaned = otherNorm.replaceAll("[^0-9.]", "");
                if (!cleaned.isEmpty() && cleaned.chars().filter(ch -> ch == '.').count() <= 1) {
                    try {
                        BigDecimal num = new BigDecimal(cleaned);
                        if (num.compareTo(BigDecimal.ZERO) > 0 && num.toPlainString().length() <= 6) {
                            return num;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return null;
    }

    private BigDecimal matchCurrency(String text) {
        Matcher m = CURRENCY_NUM.matcher(text);
        if (m.find()) {
            String raw = (m.group(1) != null ? m.group(1) : m.group(2)).replace(",", "");
            try {
                BigDecimal val = new BigDecimal(raw);
                return val.compareTo(BigDecimal.ZERO) > 0 ? val : null;
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private BigDecimal extractDecimal(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        if (m.find()) {
            try {
                BigDecimal val = new BigDecimal(m.group(1).replace(",", "").trim());
                return val.compareTo(BigDecimal.ZERO) > 0 ? val : null;
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private String inferCategory(String text) {
        if (text == null) return "OTHER";
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("toll") || lower.contains("plaza") || lower.contains("fastag")) return "TOLL_RECEIPT";
        if (lower.contains("diesel") || lower.contains("petrol") || lower.contains("pump")) return "FUEL_BILL";
        if (lower.contains("parking")) return "PARKING_RECEIPT";
        return RegionalTextNormalizer.detectCategoryFromVoice(text);
    }

    private static double clampScore(double score) {
        if (Double.isNaN(score) || Double.isInfinite(score)) return 0.0;
        return Math.max(0.0, Math.min(1.0, score));
    }

    private static String safeNormalizeDigits(String text) {
        if (text == null) return "";
        String normalized = RegionalTextNormalizer.normalizeDigitsAcrossIndianScripts(text);
        return normalized != null ? normalized : text;
    }

    private static String normalizePunctuation(String text) {
        if (text == null) return "";
        return text
                .replace('：', ':')
                .replace('（', '(')
                .replace('）', ')')
                .replace('，', ',')
                .replace('\u00A0', ' ');
    }

    private static String normalizeOcrLine(String line) {
        if (line == null || line.isBlank()) return "";
        return normalizePunctuation(line)
                .replaceAll("(\\d{4}[-/]\\d{2}[-/]\\d{2})(\\d{1,2}[:.]\\d{2}(?:[:.]\\d{2})?)", "$1 $2")
                .replaceAll("(\\d{1,2}[-/]\\d{1,2}[-/]\\d{2,4})(\\d{1,2}[:.]\\d{2}(?:[:.]\\d{2})?)", "$1 $2")
                .replaceAll("[ \\t]+", " ")
                .trim();
    }

    private static String normalizeDate(String token) {
        String cleaned = token.replace('/', '-').trim();
        String[] parts = cleaned.split("-");
        if (parts.length == 3 && parts[0].length() <= 2 && parts[2].length() == 4) {
            String day = parts[0].length() == 1 ? "0" + parts[0] : parts[0];
            String month = parts[1].length() == 1 ? "0" + parts[1] : parts[1];
            return parts[2] + "-" + month + "-" + day;
        }
        return cleaned;
    }

    private static String resolveServiceUrl(String configuredUrl) {
        String url = (configuredUrl == null || configuredUrl.isBlank())
                ? DEFAULT_OCR_URL
                : configuredUrl.trim();
        url = stripTrailingSlash(url.replaceAll("/+$", ""));
        if (url.toLowerCase(Locale.ROOT).endsWith("/ocr")) {
            url = stripTrailingSlash(url.substring(0, url.length() - 4));
        }
        return url.isBlank() ? DEFAULT_OCR_URL : url;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    public static class OcrSidecarException extends RuntimeException {
        public OcrSidecarException(String message) {
            super(message);
        }

        public OcrSidecarException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    @Data
    public static class SidecarResponse {
        private List<OcrLine> lines;
        private String rawText;
    }

    @Data
    public static class OcrLine {
        private String text;
        private double score;
        private double x;
        private double y;
        private double h;
    }

    @Data
    public static class OcrResult {
        private BigDecimal extractedAmount;
        private BigDecimal fareAmount;
        private BigDecimal penaltyAmount;
        private Long extractedOdometer;
        private String extractedDate;
        private String extractedTime;
        private String vehicleNumber;
        private String transactionId;
        private String detectedCategory;
        private String confidence;
        private boolean needsManualReview;
        private String languageSpecUsed;
        private String rawText;
    }
}