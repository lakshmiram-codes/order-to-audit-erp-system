package com.factory.orderaudit.reports;

import com.lowagie.text.*;
import com.lowagie.text.Font;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.factory.orderaudit.reports.ReportDtos.ReportTableDto;

@Service
public class ReportExportService {

    public byte[] exportCsv(ReportTableDto report) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             OutputStreamWriter writer = new OutputStreamWriter(baos, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader(report.columns().toArray(String[]::new))
                     .build())) {
            for (List<String> row : report.rows()) {
                printer.printRecord(row);
            }
            printer.flush();
            return baos.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to export CSV report", e);
        }
    }

    public byte[] exportExcel(ReportTableDto report) {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet(report.reportKey().substring(0, Math.min(30, report.reportKey().length())));

            CellStyle headerStyle = workbook.createCellStyle();
            org.apache.poi.ss.usermodel.Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);

            org.apache.poi.ss.usermodel.Row titleRow = sheet.createRow(0);
            titleRow.createCell(0).setCellValue(report.title());

            org.apache.poi.ss.usermodel.Row headerRow = sheet.createRow(2);
            for (int c = 0; c < report.columns().size(); c++) {
                org.apache.poi.ss.usermodel.Cell cell = headerRow.createCell(c);
                cell.setCellValue(report.columns().get(c));
                cell.setCellStyle(headerStyle);
            }

            for (int r = 0; r < report.rows().size(); r++) {
                org.apache.poi.ss.usermodel.Row dataRow = sheet.createRow(r + 3);
                List<String> vals = report.rows().get(r);
                for (int c = 0; c < vals.size(); c++) {
                    dataRow.createCell(c).setCellValue(vals.get(c));
                }
            }

            for (int c = 0; c < report.columns().size(); c++) {
                sheet.autoSizeColumn(c);
            }

            workbook.write(baos);
            return baos.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to export Excel report", e);
        }
    }

    public byte[] exportPdf(ReportTableDto report) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4.rotate(), 24, 24, 24, 24);
            PdfWriter.getInstance(doc, baos);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, new Color(15, 23, 42));
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.DARK_GRAY);
            Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.BLACK);
            Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 8, Color.DARK_GRAY);

            doc.add(new Paragraph(report.title(), titleFont));
            doc.add(new Paragraph(report.subtitle(), subFont));
            doc.add(new Paragraph(" "));

            int colCount = Math.max(1, report.columns().size());
            PdfPTable table = new PdfPTable(colCount);
            table.setWidthPercentage(100);

            for (String col : report.columns()) {
                PdfPCell c = new PdfPCell(new Phrase(col, headerFont));
                c.setBackgroundColor(new Color(241, 245, 249));
                c.setPadding(4);
                table.addCell(c);
            }

            for (List<String> row : report.rows()) {
                for (String val : row) {
                    PdfPCell c = new PdfPCell(new Phrase(val != null ? val : "", cellFont));
                    c.setPadding(4);
                    table.addCell(c);
                }
            }
            doc.add(table);
            if (report.totals() != null && !report.totals().isEmpty()) {
                doc.add(new Paragraph(" "));
                StringBuilder sb = new StringBuilder("Summary Totals: ");
                report.totals().forEach((k, v) -> sb.append(k).append("=").append(v).append("  "));
                doc.add(new Paragraph(sb.toString(), headerFont));
            }
            doc.close();
            return baos.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to export PDF report", e);
        }
    }
}
