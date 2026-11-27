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
import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
public class InvoicePdfService {

    private final AppProperties appProperties;

    /**
     * Generates a Tax Invoice (GST) PDF strictly from persisted invoice snapshot fields
     * without recalculating GST or reading mutable master data where snapshots exist.
     */
    public byte[] generateInvoicePdf(Invoice invoice) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 32, 32, 32, 32);
            PdfWriter.getInstance(doc, baos);
            doc.open();

            Color slateDark = new Color(15, 23, 42);
            Color headerBg = new Color(241, 245, 249);
            Color borderGray = new Color(203, 213, 225);

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, slateDark);
            Font headingFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, slateDark);
            Font normalFont = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, new Color(51, 65, 85));
            Font smallMutedFont = FontFactory.getFont(FontFactory.HELVETICA, 7.5f, new Color(100, 116, 139));
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8.5f, Color.BLACK);

            String sellerName = nonBlank(invoice.getSellerName(), appProperties.getFactory().getName());
            String sellerAddress = nonBlank(invoice.getSellerAddress(), appProperties.getFactory().getAddress());
            String customerName = nonBlank(invoice.getCustomerName(), invoice.getCustomer().getName());
            String customerAddress = nonBlank(invoice.getCustomerBillingAddress(), invoice.getCustomer().getBillingAddress());
            String terms = nonBlank(invoice.getTermsAndConditions(), appProperties.getFactory().getTermsAndConditions());

            Paragraph title = new Paragraph("TAX INVOICE (GST)", titleFont);
            title.setAlignment(Element.ALIGN_CENTER);
            doc.add(title);

            Paragraph sub = new Paragraph("Original for Recipient | Internal ERP Demo GST Document", smallMutedFont);
            sub.setAlignment(Element.ALIGN_CENTER);
            doc.add(sub);
            doc.add(new Paragraph(" "));

            // Seller & Invoice Metadata Table
            PdfPTable headerTable = new PdfPTable(2);
            headerTable.setWidthPercentage(100);
            headerTable.setWidths(new float[]{54, 46});

            PdfPCell sellerCell = borderedCell(borderGray, 8);
            sellerCell.addElement(new Paragraph("Supplier / Factory:", smallMutedFont));
            sellerCell.addElement(new Paragraph(sellerName, headingFont));
            sellerCell.addElement(new Paragraph(sellerAddress, normalFont));
            sellerCell.addElement(new Paragraph("GSTIN (Demo): " + invoice.getSellerGstin(), boldFont));
            sellerCell.addElement(new Paragraph("State: " + invoice.getSellerState() + " (Code: " + invoice.getSellerStateCode() + ")", normalFont));
            headerTable.addCell(sellerCell);

            PdfPCell metaCell = borderedCell(borderGray, 8);
            metaCell.addElement(new Paragraph("Invoice Details:", smallMutedFont));
            metaCell.addElement(new Paragraph("Invoice No: " + invoice.getInvoiceNumber(), boldFont));
            metaCell.addElement(new Paragraph("Financial Year: " + invoice.getFinancialYear(), normalFont));
            metaCell.addElement(new Paragraph("Invoice Date: " + invoice.getInvoiceDate(), normalFont));
            metaCell.addElement(new Paragraph("Sales Order Ref: " + invoice.getSalesOrder().getOrderNumber(), normalFont));
            metaCell.addElement(new Paragraph("Status: " + invoice.getStatus() + " | Fulfilment: " + invoice.getFulfilmentStatus(), normalFont));
            headerTable.addCell(metaCell);
            doc.add(headerTable);
            doc.add(new Paragraph(" "));

            // Customer / Bill-To Snapshot Details
            PdfPTable buyerTable = new PdfPTable(1);
            buyerTable.setWidthPercentage(100);
            PdfPCell buyerCell = borderedCell(borderGray, 8);
            buyerCell.addElement(new Paragraph("Bill To / Place of Supply:", headingFont));
            buyerCell.addElement(new Paragraph(customerName, boldFont));
            if (customerAddress != null && !customerAddress.isBlank()) {
                buyerCell.addElement(new Paragraph("Billing Address: " + customerAddress, normalFont));
            }
            buyerCell.addElement(new Paragraph(
                    "Customer GSTIN: " + (invoice.getCustomerGstin() != null && !invoice.getCustomerGstin().isBlank()
                            ? invoice.getCustomerGstin()
                            : "Unregistered / B2C"),
                    normalFont));
            buyerCell.addElement(new Paragraph(
                    "Place of Supply: " + invoice.getPlaceOfSupply()
                            + " (State Code: " + invoice.getPlaceOfSupplyCode() + ") | Supply Type: "
                            + (invoice.isInterState() ? "Inter-State (IGST)" : "Intra-State (CGST + SGST)"),
                    normalFont));
            buyerTable.addCell(buyerCell);
            doc.add(buyerTable);
            doc.add(new Paragraph(" "));

            // Line Items Table
            PdfPTable itemsTable = new PdfPTable(10);
            itemsTable.setWidthPercentage(100);
            itemsTable.setWidths(new float[]{22, 10, 9, 8, 11, 7, 8, 8, 8, 9});

            String[] headers = {"Item & Pack Size", "HSN", "Qty", "Rate", "Taxable", "GST%", "CGST", "SGST", "IGST", "Total"};
            for (String h : headers) {
                PdfPCell c = new PdfPCell(new Phrase(h, boldFont));
                c.setBackgroundColor(headerBg);
                c.setBorderColor(borderGray);
                c.setPadding(5);
                itemsTable.addCell(c);
            }

            for (InvoiceItem item : invoice.getItems()) {
                String desc = item.getDescription();
                if (item.getPackLabel() != null && !item.getPackLabel().isBlank() && !desc.contains(item.getPackLabel())) {
                    desc = desc + " (" + item.getPackLabel() + ")";
                }
                itemsTable.addCell(cell(desc, normalFont, Element.ALIGN_LEFT, borderGray));
                itemsTable.addCell(cell(item.getHsnCode(), normalFont, Element.ALIGN_CENTER, borderGray));
                itemsTable.addCell(cell(item.getQuantity().stripTrailingZeros().toPlainString() + " " + item.getUnitCode(), normalFont, Element.ALIGN_RIGHT, borderGray));
                itemsTable.addCell(cell(item.getUnitPrice().toPlainString(), normalFont, Element.ALIGN_RIGHT, borderGray));
                itemsTable.addCell(cell(item.getTaxableValue().toPlainString(), normalFont, Element.ALIGN_RIGHT, borderGray));
                itemsTable.addCell(cell(item.getGstRate().stripTrailingZeros().toPlainString() + "%", normalFont, Element.ALIGN_RIGHT, borderGray));
                itemsTable.addCell(cell(item.getCgstAmount().toPlainString(), normalFont, Element.ALIGN_RIGHT, borderGray));
                itemsTable.addCell(cell(item.getSgstAmount().toPlainString(), normalFont, Element.ALIGN_RIGHT, borderGray));
                itemsTable.addCell(cell(item.getIgstAmount().toPlainString(), normalFont, Element.ALIGN_RIGHT, borderGray));
                itemsTable.addCell(cell(item.getLineTotal().toPlainString(), boldFont, Element.ALIGN_RIGHT, borderGray));
            }
            doc.add(itemsTable);
            doc.add(new Paragraph(" "));

            // Totals Table
            PdfPTable totalsTable = new PdfPTable(2);
            totalsTable.setWidthPercentage(46);
            totalsTable.setHorizontalAlignment(Element.ALIGN_RIGHT);
            addTotalRow(totalsTable, "Taxable Value (INR)", invoice.getTaxableTotal().toPlainString(), normalFont, borderGray);
            addTotalRow(totalsTable, "CGST (INR)", invoice.getCgstTotal().toPlainString(), normalFont, borderGray);
            addTotalRow(totalsTable, "SGST (INR)", invoice.getSgstTotal().toPlainString(), normalFont, borderGray);
            addTotalRow(totalsTable, "IGST (INR)", invoice.getIgstTotal().toPlainString(), normalFont, borderGray);
            addTotalRow(totalsTable, "Grand Total (INR)", invoice.getGrandTotal().toPlainString(), boldFont, borderGray);
            if (invoice.getCreditNoteAmount() != null && invoice.getCreditNoteAmount().compareTo(BigDecimal.ZERO) > 0) {
                addTotalRow(totalsTable, "Credit Notes Reversed (INR)", invoice.getCreditNoteAmount().toPlainString(), normalFont, borderGray);
                addTotalRow(totalsTable, "Net Invoice Value (INR)",
                        invoice.getGrandTotal().subtract(invoice.getCreditNoteAmount()).max(BigDecimal.ZERO).toPlainString(),
                        boldFont, borderGray);
            }
            doc.add(totalsTable);
            doc.add(new Paragraph(" "));

            // Terms & Conditions + Authorized Signatory
            PdfPTable footerTable = new PdfPTable(2);
            footerTable.setWidthPercentage(100);
            footerTable.setWidths(new float[]{60, 40});

            PdfPCell termsCell = borderedCell(borderGray, 8);
            termsCell.addElement(new Paragraph("Terms & Conditions:", headingFont));
            termsCell.addElement(new Paragraph(terms, smallMutedFont));
            footerTable.addCell(termsCell);

            PdfPCell sigCell = borderedCell(borderGray, 8);
            Paragraph forSeller = new Paragraph("For " + sellerName, boldFont);
            forSeller.setAlignment(Element.ALIGN_RIGHT);
            sigCell.addElement(forSeller);
            sigCell.addElement(new Paragraph(" ", normalFont));
            sigCell.addElement(new Paragraph(" ", normalFont));
            Paragraph authSig = new Paragraph("Authorized Signatory", normalFont);
            authSig.setAlignment(Element.ALIGN_RIGHT);
            sigCell.addElement(authSig);
            footerTable.addCell(sigCell);
            doc.add(footerTable);

            doc.add(new Paragraph(" "));
            doc.add(new Paragraph(
                    "Note: Demo GST Tax Invoice generated from immutable ERP snapshots (not connected to live NIC/IRP e-Invoice portal).",
                    smallMutedFont));
            doc.close();
            return baos.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate invoice PDF", e);
        }
    }

    private String nonBlank(String primary, String fallback) {
        return (primary != null && !primary.isBlank()) ? primary : fallback;
    }

    private PdfPCell borderedCell(Color borderColor, int padding) {
        PdfPCell cell = new PdfPCell();
        cell.setBorderColor(borderColor);
        cell.setPadding(padding);
        return cell;
    }

    private PdfPCell cell(String text, Font font, int align, Color borderColor) {
        PdfPCell c = new PdfPCell(new Phrase(text, font));
        c.setPadding(4.5f);
        c.setBorderColor(borderColor);
        c.setHorizontalAlignment(align);
        return c;
    }

    private void addTotalRow(PdfPTable table, String label, String value, Font font, Color borderColor) {
        table.addCell(cell(label, font, Element.ALIGN_LEFT, borderColor));
        table.addCell(cell(value, font, Element.ALIGN_RIGHT, borderColor));
    }
}
