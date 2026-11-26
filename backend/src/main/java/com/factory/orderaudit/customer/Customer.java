package com.factory.orderaudit.customer;

import com.factory.orderaudit.user.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "customers")
@Getter
@Setter
@NoArgsConstructor
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String code;

    @Column(nullable = false, length = 150)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "customer_type", nullable = false, length = 30)
    private CustomerType customerType;

    @Column(length = 20)
    private String gstin;

    @Column(length = 15)
    private String pan;

    @Column(name = "contact_person", length = 120)
    private String contactPerson;

    @Column(name = "billing_address", columnDefinition = "TEXT")
    private String billingAddress;

    @Column(name = "shipping_address", columnDefinition = "TEXT")
    private String shippingAddress;

    @Column(length = 80)
    private String city;

    @Column(nullable = false, length = 80)
    private String state;

    @Column(name = "state_code", nullable = false, length = 10)
    private String stateCode;

    @Column(length = 15)
    private String pincode;

    @Column(nullable = false, length = 80)
    private String country = "India";

    @Column(length = 20)
    private String phone;

    @Column(length = 120)
    private String email;

    @Column(name = "payment_terms", nullable = false, length = 100)
    private String paymentTerms = "Net 30";

    @Column(name = "credit_limit", nullable = false, precision = 14, scale = 2)
    private BigDecimal creditLimit = BigDecimal.ZERO;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_salesman_id")
    private User assignedSalesman;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = OffsetDateTime.now();
}
