package com.factory.orderaudit.invoice;

import com.factory.orderaudit.config.AppProperties;
import com.lowagie.text.*;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;

@Service
@RequiredArgsConstructor
public class InvoicePdfService {

    private final AppProperties appProperties;

    public byte[] generateInvoicePdf(Invoice invoice) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(doc, baos);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, new Color(15, 23, 42));
            Font headingFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, new Color(15, 23, 42));
            Font normalFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.DARK_GRAY);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.BLACK);

            Paragraph title = new Paragraph("TAX INVOICE (GST)", titleFont);
            title.setAlignment(Element.ALIGN_CENTER);
            doc.add(title);
            doc.add(new Paragraph(" "));

            // Seller & Invoice Metadata Table
            PdfPTable headerTable = new PdfPTable(2);
            headerTable.setWidthPercentage(100);
            headerTable.setWidths(new float[]{55, 45});

            PdfPCell sellerCell = new PdfPCell();
            sellerCell.setPadding(8);
            sellerCell.addElement(new Paragraph(appProperties.getFactory().getName(), headingFont));
            sellerCell.addElement(new Paragraph(appProperties.getFactory().getAddress(), normalFont));
            sellerCell.addElement(new Paragraph("GSTIN: " + invoice.getSellerGstin(), boldFont));
            sellerCell.addElement(new Paragraph("State: " + invoice.getSellerState() + " (" + invoice.getSellerStateCode() + ")", normalFont));
            headerTable.addCell(sellerCell);

            PdfPCell metaCell = new PdfPCell();
            metaCell.setPadding(8);
            metaCell.addElement(new Paragraph("Invoice No: " + invoice.getInvoiceNumber(), boldFont));
            metaCell.addElement(new Paragraph("Financial Year: " + invoice.getFinancialYear(), normalFont));
            metaCell.addElement(new Paragraph("Invoice Date: " + invoice.getInvoiceDate(), normalFont));
            metaCell.addElement(new Paragraph("Order Ref: " + invoice.getSalesOrder().getOrderNumber(), normalFont));
            metaCell.addElement(new Paragraph("Status: " + invoice.getStatus(), normalFont));
            headerTable.addCell(metaCell);
            doc.add(headerTable);
            doc.add(new Paragraph(" "));

            // Customer Details
            PdfPTable buyerTable = new PdfPTable(1);
            buyerTable.setWidthPercentage(100);
            PdfPCell buyerCell = new PdfPCell();
            buyerCell.setPadding(8);
            buyerCell.addElement(new Paragraph("Bill To / Place of Supply:", headingFont));
            buyerCell.addElement(new Paragraph(invoice.getCustomer().getName(), boldFont));
            buyerCell.addElement(new Paragraph("Customer GSTIN: " + (invoice.getCustomerGstin() != null ? invoice.getCustomerGstin() : "Unregistered / B2C"), normalFont));
            buyerCell.addElement(new Paragraph("Place of Supply: " + invoice.getPlaceOfSupply() + " (Code: " + invoice.getPlaceOfSupplyCode() + ") | " + (invoice.isInterState() ? "Inter-State (IGST)" : "Intra-State (CGST + SGST)"), normalFont));
            buyerTable.addCell(buyerCell);
            doc.add(buyerTable);
            doc.add(new Paragraph(" "));

            // Line Items Table
            PdfPTable itemsTable = new PdfPTable(9);
            itemsTable.setWidthPercentage(100);
            itemsTable.setWidths(new float[]{22, 10, 9, 9, 12, 9, 9, 9, 11});

            String[] headers = {"Description", "HSN", "Qty", "Rate", "Taxable", "CGST", "SGST", "IGST", "Total"};
            for (String h : headers) {
                PdfPCell c = new PdfPCell(new Phrase(h, boldFont));
                c.setBackgroundColor(new Color(241, 245, 249));
                c.setPadding(5);
                itemsTable.addCell(c);
            }

            for (InvoiceItem item : invoice.getItems()) {
                itemsTable.addCell(cell(item.getDescription(), normalFont, Element.ALIGN_LEFT));
                itemsTable.addCell(cell(item.getHsnCode(), normalFont, Element.ALIGN_CENTER));
                itemsTable.addCell(cell(item.getQuantity().stripTrailingZeros().toPlainString() + " " + item.getUnitCode(), normalFont, Element.ALIGN_RIGHT));
                itemsTable.addCell(cell(item.getUnitPrice().toPlainString(), normalFont, Element.ALIGN_RIGHT));
                itemsTable.addCell(cell(item.getTaxableValue().toPlainString(), normalFont, Element.ALIGN_RIGHT));
                itemsTable.addCell(cell(item.getCgstAmount().toPlainString(), normalFont, Element.ALIGN_RIGHT));
                itemsTable.addCell(cell(item.getSgstAmount().toPlainString(), normalFont, Element.ALIGN_RIGHT));
                itemsTable.addCell(cell(item.getIgstAmount().toPlainString(), normalFont, Element.ALIGN_RIGHT));
                itemsTable.addCell(cell(item.getLineTotal().toPlainString(), boldFont, Element.ALIGN_RIGHT));
            }
            doc.add(itemsTable);
            doc.add(new Paragraph(" "));

            // Totals
            PdfPTable totalsTable = new PdfPTable(2);
            totalsTable.setWidthPercentage(45);
            totalsTable.setHorizontalAlignment(Element.ALIGN_RIGHT);
            addTotalRow(totalsTable, "Taxable Value (INR)", invoice.getTaxableTotal().toPlainString(), normalFont);
            addTotalRow(totalsTable, "CGST (INR)", invoice.getCgstTotal().toPlainString(), normalFont);
            addTotalRow(totalsTable, "SGST (INR)", invoice.getSgstTotal().toPlainString(), normalFont);
            addTotalRow(totalsTable, "IGST (INR)", invoice.getIgstTotal().toPlainString(), normalFont);
            addTotalRow(totalsTable, "Grand Total (INR)", invoice.getGrandTotal().toPlainString(), boldFont);
            addTotalRow(totalsTable, "Paid / Allocated (INR)", invoice.getAllocatedAmount().toPlainString(), normalFont);
            addTotalRow(totalsTable, "Balance Due (INR)", invoice.getOutstandingAmount().toPlainString(), boldFont);
            doc.add(totalsTable);

            doc.add(new Paragraph(" "));
            doc.add(new Paragraph("Note: System-generated tax invoice for internal ERP audit trail (not linked to live e-Invoice portal).", normalFont));
            doc.close();
            return baos.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate invoice PDF", e);
        }
    }

    private PdfPCell cell(String text, Font font, int align) {
        PdfPCell c = new PdfPCell(new Phrase(text, font));
        c.setPadding(5);
        c.setHorizontalAlignment(align);
        return c;
    }

    private void addTotalRow(PdfPTable table, String label, String value, Font font) {
        table.addCell(cell(label, font, Element.ALIGN_LEFT));
        table.addCell(cell(value, font, Element.ALIGN_RIGHT));
    }
}
