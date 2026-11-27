package com.factory.orderaudit.invoice;

import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.sales.SalesOrder;
import com.factory.orderaudit.user.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "invoices")
@Getter
@Setter
@NoArgsConstructor
public class Invoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "invoice_number", nullable = false, unique = true, length = 50)
    private String invoiceNumber;

    @Column(name = "financial_year", nullable = false, length = 15)
    private String financialYear;

    @Column(name = "invoice_date", nullable = false)
    private LocalDate invoiceDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sales_order_id", nullable = false, unique = true)
    private SalesOrder salesOrder;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "seller_gstin", nullable = false, length = 20)
    private String sellerGstin;

    @Column(name = "seller_name", length = 150)
    private String sellerName;

    @Column(name = "seller_address", length = 500)
    private String sellerAddress;

    @Column(name = "seller_state", nullable = false, length = 80)
    private String sellerState;

    @Column(name = "seller_state_code", nullable = false, length = 10)
    private String sellerStateCode;

    @Column(name = "customer_name", length = 150)
    private String customerName;

    @Column(name = "customer_billing_address", columnDefinition = "TEXT")
    private String customerBillingAddress;

    @Column(name = "customer_gstin", length = 20)
    private String customerGstin;

    @Column(name = "terms_and_conditions", length = 500)
    private String termsAndConditions;

    @Column(name = "fulfilment_status", nullable = false, length = 30)
    private String fulfilmentStatus = "PENDING_DISPATCH";

    @Column(name = "place_of_supply", nullable = false, length = 80)
    private String placeOfSupply;

    @Column(name = "place_of_supply_code", nullable = false, length = 10)
    private String placeOfSupplyCode;

    @Column(name = "is_inter_state", nullable = false)
    private boolean interState;

    @Column(name = "taxable_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal taxableTotal;

    @Column(name = "cgst_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal cgstTotal = BigDecimal.ZERO;

    @Column(name = "sgst_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal sgstTotal = BigDecimal.ZERO;

    @Column(name = "igst_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal igstTotal = BigDecimal.ZERO;

    @Column(name = "grand_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal grandTotal;

    @Column(name = "allocated_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal allocatedAmount = BigDecimal.ZERO;

    @Column(name = "credit_note_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal creditNoteAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private InvoiceStatus status = InvoiceStatus.POSTED;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<InvoiceItem> items = new ArrayList<>();

    public BigDecimal getOutstandingAmount() {
        return grandTotal.subtract(allocatedAmount).subtract(creditNoteAmount).max(BigDecimal.ZERO);
    }
}
