package com.fleetledger.service;

import com.fleetledger.model.IndianLanguage;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.sourceforge.tess4j.Tesseract;
import net.sourceforge.tess4j.TesseractException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class OcrExtractionService {

    private final String datapath;

    private static final Pattern AMOUNT_PATTERN = Pattern.compile(
            "(?i)(?:Rs\\.?|INR|Total|Net\\s*Amt|Amount|Amt|कुल|योग|राशि|भुगतान)\\s*[:\\-]?\\s*(?:Rs\\.?)?\\s*(\\d+(?:\\.\\d{1,2})?)");
    private static final Pattern ODOMETER_PATTERN = Pattern.compile(
            "(?i)(?:Odo|Odometer|KM|Reading|मीटर|रीडिंग)\\s*[:\\-]?\\s*(\\d{2,7})");
    private static final Pattern DATE_PATTERN = Pattern.compile("(\\d{2}[-/]\\d{2}[-/]\\d{2,4})");

    public OcrExtractionService(@Value("${app.ocr.datapath}") String datapath) {
        this.datapath = datapath;
    }

    public OcrResult processReceipt(MultipartFile file, IndianLanguage language) {
        File tempFile = null;
        try {
            tempFile = convertMultiPartToFile(file);
            Tesseract tesseract = createTesseractInstance(language);
            String extractedText;

            String originalName = file.getOriginalFilename();
            if (originalName != null && originalName.toLowerCase().endsWith(".pdf")) {
                extractedText = extractTextFromPdf(tesseract, tempFile);
            } else {
                extractedText = tesseract.doOCR(tempFile);
            }

            String normalizedText = RegionalTextNormalizer.normalizeDigitsAcrossIndianScripts(extractedText);
            return parseExtractedText(extractedText, normalizedText);
        } catch (Exception e) {
            log.error("OCR processing failed", e);
            throw new RuntimeException("Failed to extract details from receipt: " + e.getMessage(), e);
        } finally {
            if (tempFile != null && tempFile.exists()) {
                tempFile.delete();
            }
        }
    }

    private Tesseract createTesseractInstance(IndianLanguage language) {
        // Creating per-call Tesseract avoids thread-safety issues across concurrent driver scans
        Tesseract tesseract = new Tesseract();
        tesseract.setDatapath(datapath);
        String langSpec = resolveAvailableLanguageSpec(language);
        tesseract.setLanguage(langSpec);
        tesseract.setPageSegMode(1);
        return tesseract;
    }

    private String resolveAvailableLanguageSpec(IndianLanguage language) {
    Path engFile = Path.of(datapath, "eng.traineddata");
    if (!Files.exists(engFile)) {
        throw new IllegalStateException("Missing required eng.traineddata in " + datapath);
    }
    if (language == null || language == IndianLanguage.ENGLISH) {
        return "eng";
    }
    Path regionalFile = Path.of(datapath, language.getTesseractCode() + ".traineddata");
    if (Files.exists(regionalFile)) {
        return RegionalTextNormalizer.buildTesseractLangSpec(language);
    }
    log.warn("Missing {}.traineddata in {}; falling back to eng", language.getTesseractCode(), datapath);
    return "eng";
    }

    private String resolveAvailableLanguageSpec(IndianLanguage language) {
        if (language == null || language == IndianLanguage.ENGLISH) {
            return "eng";
        }
        Path regionalFile = Path.of(datapath, language.getTesseractCode() + ".traineddata");
        if (Files.exists(regionalFile)) {
            return RegionalTextNormalizer.buildTesseractLangSpec(language);
        }
        log.warn("Missing {}.traineddata in {}; falling back to eng", language.getTesseractCode(), datapath);
        return "eng";
    }

    private String extractTextFromPdf(Tesseract tesseract, File pdfFile) throws IOException, TesseractException {
        try (PDDocument document = PDDocument.load(pdfFile)) {
            PDFRenderer renderer = new PDFRenderer(document);
            BufferedImage image = renderer.renderImageWithDPI(0, 300);
            return tesseract.doOCR(image);
        }
    }

    private OcrResult parseExtractedText(String rawText, String normalizedText) {
        OcrResult result = new OcrResult();
        result.setRawText(rawText);

        Matcher amountMatcher = AMOUNT_PATTERN.matcher(normalizedText);
        if (amountMatcher.find()) {
            try {
                result.setExtractedAmount(new BigDecimal(amountMatcher.group(1)));
            } catch (NumberFormatException ignored) {
            }
        }

        Matcher odoMatcher = ODOMETER_PATTERN.matcher(normalizedText);
        if (odoMatcher.find()) {
            try {
                result.setExtractedOdometer(Long.parseLong(odoMatcher.group(1)));
            } catch (NumberFormatException ignored) {
            }
        }

        Matcher dateMatcher = DATE_PATTERN.matcher(normalizedText);
        if (dateMatcher.find()) {
            result.setExtractedDate(dateMatcher.group(1));
        }

        return result;
    }

    private File convertMultiPartToFile(MultipartFile file) throws IOException {
        String safeName = file.getOriginalFilename() != null
                ? file.getOriginalFilename().replaceAll("[^a-zA-Z0-9._-]", "_")
                : "upload.bin";
        File convFile = File.createTempFile("receipt-", "-" + safeName);
        try (FileOutputStream fos = new FileOutputStream(convFile)) {
            fos.write(file.getBytes());
        }
        return convFile;
    }

    @Data
    public static class OcrResult {
        private BigDecimal extractedAmount;
        private Long extractedOdometer;
        private String extractedDate;
        private String rawText;
    }
}
