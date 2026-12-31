package com.fleetledger.service;

import com.fleetledger.model.Expense;
import com.fleetledger.model.Trip;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;

@Service
public class TripSummaryPdfService {

    private static final DateTimeFormatter TS_FORMAT =
            DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm").withZone(ZoneId.of("Asia/Kolkata"));

    private static final Color HEADER_BG = new Color(30, 41, 59);
    private static final Color SUBTLE_BG = new Color(248, 250, 252);
    private static final Color BORDER_COLOR = new Color(203, 213, 225);
    private static final Color PROFIT_COLOR = new Color(22, 101, 52);
    private static final Color LOSS_COLOR = new Color(185, 28, 28);

    public byte[] buildPdf(
            Trip trip,
            List<Expense> expenses,
            BigDecimal revenue,
            BigDecimal totalExpense,
            BigDecimal netProfitOrLoss
    ) {
        if (trip == null) {
            throw new IllegalArgumentException("Trip must not be null");
        }
        List<Expense> safeExpenses = expenses != null ? expenses : Collections.emptyList();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 36, 36, 36, 36);

        try {
            PdfWriter.getInstance(document, out);
            document.open();

            Font titleFont = new Font(Font.HELVETICA, 18, Font.BOLD, HEADER_BG);
            Font sectionFont = new Font(Font.HELVETICA, 12, Font.BOLD, HEADER_BG);
            Font labelFont = new Font(Font.HELVETICA, 9, Font.BOLD, new Color(71, 85, 105));
            Font valueFont = new Font(Font.HELVETICA, 9, Font.NORMAL, Color.BLACK);
            Font thFont = new Font(Font.HELVETICA, 9, Font.BOLD, Color.WHITE);
            Font tdFont = new Font(Font.HELVETICA, 8.5f, Font.NORMAL, Color.BLACK);

            // Title Header
            Paragraph title = new Paragraph("Fleet Ledger - Trip Summary Report", titleFont);
            title.setSpacingAfter(4);
            document.add(title);

            String tripCode = (trip.getPublicId() != null && !trip.getPublicId().isBlank())
                    ? trip.getPublicId()
                    : "#" + trip.getId();
            Paragraph meta = new Paragraph(
                    "Trip: " + tripCode
                            + "  |  Status: " + safe(trip.getStatus())
                            + "  |  Generated: " + TS_FORMAT.format(Instant.now()),
                    new Font(Font.HELVETICA, 8.5f, Font.NORMAL, new Color(100, 116, 139))
            );
            meta.setSpacingAfter(14);
            document.add(meta);

            // Trip Details Section
            Paragraph detailsHeading = new Paragraph("Trip Details", sectionFont);
            detailsHeading.setSpacingAfter(6);
            document.add(detailsHeading);

            PdfPTable infoTable = new PdfPTable(4);
            infoTable.setWidthPercentage(100);
            infoTable.setWidths(new float[]{1.2f, 2.0f, 1.2f, 2.0f});
            infoTable.setSpacingAfter(14);

            addInfoPair(
                    infoTable,
                    "Source", safe(trip.getOrigin()),
                    "Destination", safe(trip.getDestination()),
                    labelFont, valueFont
            );
            addInfoPair(
                    infoTable,
                    "Party", safe(trip.getPartyName()),
                    "Vehicle ID", safe(trip.getVehicleId()),
                    labelFont, valueFont
            );
            addInfoPair(
                    infoTable,
                    "Driver ID", safe(trip.getDriverId()),
                    "Advance Given", "Rs. " + formatMoney(trip.getAdvanceGiven()),
                    labelFont, valueFont
            );

            String distanceStr = "N/A";
            if (trip.getStartOdometer() != null && trip.getEndOdometer() != null
                    && trip.getEndOdometer() >= trip.getStartOdometer()) {
                distanceStr = (trip.getEndOdometer() - trip.getStartOdometer()) + " km";
            }
            addInfoPair(
                    infoTable,
                    "Start Odometer", safe(trip.getStartOdometer()),
                    "End Odometer", safe(trip.getEndOdometer()),
                    labelFont, valueFont
            );
            addInfoPair(
                    infoTable,
                    "Distance", distanceStr,
                    "Started At", formatInstant(trip.getStartedAt()),
                    labelFont, valueFont
            );
            addInfoPair(
                    infoTable,
                    "Completed At", formatInstant(trip.getCompletedAt()),
                    "Total Entries", String.valueOf(safeExpenses.size()),
                    labelFont, valueFont
            );

            document.add(infoTable);

            // Expenses Table Section
            Paragraph expHeading = new Paragraph("Expenses Breakdown", sectionFont);
            expHeading.setSpacingAfter(6);
            document.add(expHeading);

            PdfPTable expTable = new PdfPTable(6);
            expTable.setWidthPercentage(100);
            expTable.setWidths(new float[]{1.1f, 1.5f, 1.2f, 1.5f, 1.1f, 1.1f});
            expTable.setSpacingAfter(14);

            String[] headers = {"Date", "Category", "Mode", "Status", "Receipt", "Amount (Rs.)"};
            for (int i = 0; i < headers.length; i++) {
                PdfPCell cell = new PdfPCell(new Phrase(headers[i], thFont));
                cell.setBackgroundColor(HEADER_BG);
                cell.setBorderColor(HEADER_BG);
                cell.setPadding(6);
                cell.setHorizontalAlignment(i == headers.length - 1 ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
                expTable.addCell(cell);
            }

            if (safeExpenses.isEmpty()) {
                PdfPCell empty = new PdfPCell(new Phrase("No expenses recorded for this trip.", tdFont));
                empty.setColspan(6);
                empty.setPadding(10);
                empty.setHorizontalAlignment(Element.ALIGN_CENTER);
                empty.setBorderColor(BORDER_COLOR);
                expTable.addCell(empty);
            } else {
                boolean zebra = false;
                for (Expense e : safeExpenses) {
                    Color rowBg = zebra ? SUBTLE_BG : Color.WHITE;
                    String receiptState = (e.getReceiptImageUrl() != null && !e.getReceiptImageUrl().isBlank())
                            ? "Attached"
                            : (e.getScanId() != null ? "Cleared" : "Manual");

                    addDataCell(expTable, safe(e.getExpenseDate()), tdFont, rowBg, Element.ALIGN_LEFT);
                    addDataCell(expTable, safe(e.getCategory()), tdFont, rowBg, Element.ALIGN_LEFT);
                    addDataCell(expTable, safe(e.getPaymentMode()), tdFont, rowBg, Element.ALIGN_LEFT);
                    addDataCell(expTable, safe(e.getVerificationStatus()), tdFont, rowBg, Element.ALIGN_LEFT);
                    addDataCell(expTable, receiptState, tdFont, rowBg, Element.ALIGN_LEFT);
                    addDataCell(expTable, formatMoney(e.getAmount()), tdFont, rowBg, Element.ALIGN_RIGHT);
                    zebra = !zebra;
                }
            }
            document.add(expTable);

            // Financial Summary Table
            Paragraph sumHeading = new Paragraph("Financial Summary (Profit / Loss)", sectionFont);
            sumHeading.setSpacingAfter(6);
            document.add(sumHeading);

            BigDecimal safeRevenue = revenue != null ? revenue : BigDecimal.ZERO;
            BigDecimal safeTotalExpense = totalExpense != null ? totalExpense : BigDecimal.ZERO;
            BigDecimal safeNet = netProfitOrLoss != null ? netProfitOrLoss : safeRevenue.subtract(safeTotalExpense);
            boolean isProfit = safeNet.compareTo(BigDecimal.ZERO) >= 0;

            PdfPTable summaryTable = new PdfPTable(2);
            summaryTable.setWidthPercentage(50);
            summaryTable.setHorizontalAlignment(Element.ALIGN_RIGHT);
            summaryTable.setWidths(new float[]{1.4f, 1.2f});

            addSummaryRow(summaryTable, "Total Revenue", "Rs. " + formatMoney(safeRevenue), labelFont, valueFont, Color.WHITE);
            addSummaryRow(summaryTable, "Total Expense", "Rs. " + formatMoney(safeTotalExpense), labelFont, valueFont, SUBTLE_BG);

            Font netLabelFont = new Font(Font.HELVETICA, 10, Font.BOLD, isProfit ? PROFIT_COLOR : LOSS_COLOR);
            Font netValueFont = new Font(Font.HELVETICA, 10, Font.BOLD, isProfit ? PROFIT_COLOR : LOSS_COLOR);
            String netLabel = isProfit ? "Net Profit" : "Net Loss";
            addSummaryRow(summaryTable, netLabel, "Rs. " + formatMoney(safeNet.abs()), netLabelFont, netValueFont, Color.WHITE);

            document.add(summaryTable);
            document.close();
        } catch (DocumentException ex) {
            throw new IllegalStateException("Failed to generate trip summary PDF", ex);
        }

        return out.toByteArray();
    }

    private void addInfoPair(
            PdfPTable table,
            String label1, String value1,
            String label2, String value2,
            Font labelFont, Font valueFont
    ) {
        PdfPCell l1 = new PdfPCell(new Phrase(label1, labelFont));
        l1.setBackgroundColor(SUBTLE_BG);
        l1.setBorderColor(BORDER_COLOR);
        l1.setPadding(5);
        table.addCell(l1);

        PdfPCell v1 = new PdfPCell(new Phrase(value1, valueFont));
        v1.setBorderColor(BORDER_COLOR);
        v1.setPadding(5);
        table.addCell(v1);

        PdfPCell l2 = new PdfPCell(new Phrase(label2, labelFont));
        l2.setBackgroundColor(SUBTLE_BG);
        l2.setBorderColor(BORDER_COLOR);
        l2.setPadding(5);
        table.addCell(l2);

        PdfPCell v2 = new PdfPCell(new Phrase(value2, valueFont));
        v2.setBorderColor(BORDER_COLOR);
        v2.setPadding(5);
        table.addCell(v2);
    }

    private void addDataCell(PdfPTable table, String text, Font font, Color bg, int align) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(bg);
        cell.setBorderColor(BORDER_COLOR);
        cell.setPadding(5);
        cell.setHorizontalAlignment(align);
        table.addCell(cell);
    }

    private void addSummaryRow(
            PdfPTable table,
            String label,
            String value,
            Font labelFont,
            Font valueFont,
            Color bg
    ) {
        PdfPCell lCell = new PdfPCell(new Phrase(label, labelFont));
        lCell.setBackgroundColor(bg);
        lCell.setBorder(Rectangle.BOX);
        lCell.setBorderColor(BORDER_COLOR);
        lCell.setPadding(6);
        table.addCell(lCell);

        PdfPCell vCell = new PdfPCell(new Phrase(value, valueFont));
        vCell.setBackgroundColor(bg);
        vCell.setBorder(Rectangle.BOX);
        vCell.setBorderColor(BORDER_COLOR);
        vCell.setPadding(6);
        vCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
        table.addCell(vCell);
    }

    private static String safe(Object val) {
        return val == null || val.toString().isBlank() ? "N/A" : val.toString();
    }

    private static String formatInstant(Instant instant) {
        return instant == null ? "N/A" : TS_FORMAT.format(instant);
    }

    private static String formatMoney(BigDecimal amount) {
        if (amount == null) {
            return "0.00";
        }
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}