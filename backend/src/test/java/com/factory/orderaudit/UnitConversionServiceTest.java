package com.factory.orderaudit;

import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.product.UnitOfMeasure;
import com.factory.orderaudit.product.UnitOfMeasureRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UnitConversionServiceTest {

    @Mock
    private UnitOfMeasureRepository unitRepository;

    private UnitConversionService service;

    @BeforeEach
    void setUp() {
        service = new UnitConversionService(unitRepository);
    }

    private UnitOfMeasure uom(String code, String category, String base, String factor) {
        UnitOfMeasure u = new UnitOfMeasure();
        u.setCode(code);
        u.setName(code);
        u.setCategory(category);
        u.setBaseUnitCode(base);
        u.setConversionToBase(new BigDecimal(factor));
        return u;
    }

    @Test
    void convertsKgToGramsAndBack() {
        when(unitRepository.findById("kg")).thenReturn(Optional.of(uom("kg", "WEIGHT", "g", "1000")));
        when(unitRepository.findById("g")).thenReturn(Optional.of(uom("g", "WEIGHT", "g", "1")));

        BigDecimal grams = service.convert(new BigDecimal("1.5"), "kg", "g");
        assertEquals(0, new BigDecimal("1500.0000").compareTo(grams));

        BigDecimal kgs = service.convert(new BigDecimal("400"), "g", "kg");
        assertEquals(0, new BigDecimal("0.4000").compareTo(kgs));
    }

    @Test
    void convertsCartonsToPackets() {
        when(unitRepository.findById("carton")).thenReturn(Optional.of(uom("carton", "COUNT", "packet", "20")));
        when(unitRepository.findById("packet")).thenReturn(Optional.of(uom("packet", "COUNT", "packet", "1")));

        BigDecimal packets = service.convert(new BigDecimal("9"), "carton", "packet", 20);
        assertEquals(0, new BigDecimal("180.0000").compareTo(packets));
    }

    @Test
    void convertsVolumeAndPieceUnitsPrecisely() {
        when(unitRepository.findById("litre")).thenReturn(Optional.of(uom("litre", "VOLUME", "ml", "1000")));
        when(unitRepository.findById("ml")).thenReturn(Optional.of(uom("ml", "VOLUME", "ml", "1")));

        assertEquals(0, new BigDecimal("10500.0000").compareTo(service.convert(new BigDecimal("10.5"), "litre", "ml")));
        assertEquals(0, new BigDecimal("0.2500").compareTo(service.convert(new BigDecimal("250"), "ml", "litre")));
        assertEquals(0, new BigDecimal("25.0000").compareTo(service.convert(new BigDecimal("25"), "piece", "piece")));
    }

    @Test
    void rejectsIncompatibleUnitsAcrossAllCategories() {
        when(unitRepository.findById("kg")).thenReturn(Optional.of(uom("kg", "WEIGHT", "g", "1000")));
        when(unitRepository.findById("litre")).thenReturn(Optional.of(uom("litre", "VOLUME", "ml", "1000")));
        when(unitRepository.findById("piece")).thenReturn(Optional.of(uom("piece", "COUNT", "piece", "1")));
        when(unitRepository.findById("packet")).thenReturn(Optional.of(uom("packet", "COUNT", "packet", "1")));

        assertThrows(BusinessException.class, () -> service.convert(BigDecimal.TEN, "kg", "litre"));
        assertThrows(BusinessException.class, () -> service.convert(BigDecimal.TEN, "kg", "packet"));
        assertThrows(BusinessException.class, () -> service.convert(BigDecimal.TEN, "litre", "piece"));
        assertThrows(BusinessException.class, () -> service.convert(BigDecimal.TEN, "piece", "packet"));
    }
}
