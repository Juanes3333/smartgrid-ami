package co.edu.icesi.smartgrid.monolith.cod;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regla de estados y patrón Observer del {@link CODModel}, con una topología SINTÉTICA (no es el dataset). */
class CODModelTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 29, 10, 0, 0);
    private CODModel model;
    private final List<CODModel.GridChange> seen = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        TopologyCatalog c = TopologyCatalog.load(Path.of(getClass().getResource("/cod-topologia/circuitos.csv").toURI()).getParent());
        model = new CODModel(c);
        model.addListener(seen::add);
    }

    @Test
    void loadsTopologyWithQuotedFields() {
        assertEquals(2, model.catalog().circuits().size());
        assertEquals("Zona de prueba A, norte", model.catalog().circuits().get("C-1").zone());
        assertEquals("TA", model.catalog().transformerOfDevice("MACRO-TA"));
        assertEquals("TC", model.catalog().transformerOfDevice("M4"));
    }

    @Test
    void transformerAndCircuitTakeTheWorstState() {
        model.apply("M1", "TA", T0, "VOLTAGE_SAG");
        assertEquals(GridState.ADVERTENCIA, model.transformerState("TA"));
        model.apply("M2", "TA", T0, "TAMPER_ALARM");
        assertEquals(GridState.FRAUDE, model.transformerState("TA"));
        model.apply("MACRO-TB", "TB", T0, "LAST_GASP");
        assertEquals(GridState.CORTE, model.transformerState("TB"));
        assertEquals(GridState.CORTE, model.circuitState("C-1"));
        assertEquals(GridState.NORMAL, model.circuitState("C-2"));
        model.apply("M4", "TC", T0, "OVERLOAD");
        assertEquals(GridState.SOBRECARGA, model.circuitState("C-2"));
    }

    @Test
    void normalReadingRestoresAndOldReadingsAreIgnored() {
        model.apply("M1", "TA", T0, "TAMPER_ALARM");
        assertNull(model.apply("M1", "TA", T0.minusSeconds(30), "NORMAL"), "lectura vieja no cambia el estado");
        assertEquals(GridState.FRAUDE, model.transformerState("TA"));
        CODModel.GridChange back = model.apply("M1", "TA", T0.plusSeconds(30), "NORMAL");
        assertEquals(GridState.NORMAL, model.transformerState("TA"));
        assertTrue(back.transformerChanged());
        assertEquals(GridState.FRAUDE, back.previousDeviceState());
    }

    @Test
    void observersAreNotifiedAndSnapshotRespectsAssignedZone() {
        model.apply("M3", "TB", T0, "OVERLOAD");
        model.apply("M4", "TC", T0, "NORMAL");
        assertEquals(2, seen.size());
        assertNull(model.apply("DESCONOCIDO", "TX", T0, "OVERLOAD"), "dispositivo fuera de la topología");
        String onlyC2 = model.snapshotJson(Set.of("C-2"));
        assertTrue(onlyC2.contains("\"id\":\"TC\""));
        assertFalse(onlyC2.contains("\"id\":\"TB\""), "un operador de C-2 no ve los transformadores de C-1");
        assertFalse(onlyC2.contains("OVERLOAD"), "ni los eventos de C-1");
        assertTrue(model.snapshotJson(null).contains("\"deviceId\":\"M3\""));
    }
}
