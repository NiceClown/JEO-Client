package com.justenoughoritechclient.design;

import com.google.gson.JsonParser;
import com.justenoughoritechclient.sim.ReactorLayout;
import com.justenoughoritechclient.sim.ReactorParts;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedLayoutTest {
    private static ReactorParts.Part part(String id, ReactorParts.Kind kind, int rods, int pulses) {
        return new ReactorParts.Part(id, id, null, kind, rods, pulses);
    }

    private static final ReactorParts.Part SINGLE = part("oritech:reactor_rod", ReactorParts.Kind.ROD, 1, 1);
    private static final ReactorParts.Part DOUBLE = part("oritech:reactor_double_rod", ReactorParts.Kind.ROD, 2, 4);
    private static final ReactorParts.Part VENT = part("oritech:reactor_heat_vent", ReactorParts.Kind.VENT, 0, 0);
    private static final ReactorParts.Part ABSORBER = part("oritech:reactor_heat_absorber", ReactorParts.Kind.ABSORBER, 0, 0);
    private static final ReactorParts.Part PIPE = part("oritech:reactor_heat_pipe", ReactorParts.Kind.PIPE, 0, 0);

    private static final Map<String, ReactorParts.Part> PARTS = Map.of(
            ReactorParts.Part.EMPTY.id(), ReactorParts.Part.EMPTY,
            SINGLE.id(), SINGLE,
            DOUBLE.id(), DOUBLE,
            VENT.id(), VENT,
            ABSORBER.id(), ABSORBER,
            PIPE.id(), PIPE
    );

    @Test
    void limitMatchesExpanded256() {
        assertEquals(256, SavedLayout.LIMIT);
    }

    @Test
    void fromAndResolveRoundTripPreservesEveryDimensionPortAndCell() {
        var original = new ReactorLayout();
        original.resize(3, 5, 64);
        original.setHeight(4, 64);
        original.setEnergyPorts(9);
        original.set(0, 0, SINGLE);
        original.set(1, 0, VENT);
        original.set(2, 4, DOUBLE);
        original.set(1, 2, ABSORBER);
        original.set(0, 3, PIPE);

        var encoded = SavedLayout.from(original);
        assertEquals(3, encoded.width());
        assertEquals(5, encoded.length());
        assertEquals(4, encoded.height());
        assertEquals(9, encoded.ports());
        assertEquals(15, encoded.cells().size());
        assertEquals(SINGLE.id(), encoded.cells().get(0));
        assertEquals(DOUBLE.id(), encoded.cells().get(4 * 3 + 2));

        var resolved = encoded.resolve(64, PARTS);
        assertNotNull(resolved);
        assertEquals(3, resolved.width());
        assertEquals(5, resolved.length());
        assertEquals(4, resolved.height());
        assertEquals(9, resolved.energyPorts());
        for (int z = 0; z < 5; z++) {
            for (int x = 0; x < 3; x++) {
                assertEquals(original.get(x, z).id(), resolved.get(x, z).id(), "cell " + x + "," + z);
            }
        }
    }

    @Test
    void resolveRequiresRodsWhileResolveDraftAcceptsEmptyDraft() {
        var emptyCells = Collections.nCopies(4, "");
        var draft = new SavedLayout(2, 2, 2, 1, emptyCells);
        assertNotNull(draft.resolveDraft(64, PARTS), "draft without rods should resolve for editor import");
        assertNull(draft.resolve(64, PARTS), "printer resolve must reject layouts without rods");
    }

    @Test
    void resolveDraftRejectsOutOfRangeDimensionsPortsCellCountAndUnknownParts() {
        var oneRod = List.of(SINGLE.id());
        // Invalid dimensions
        assertNull(new SavedLayout(0, 1, 1, 1, List.of()).resolveDraft(64, PARTS));
        assertNull(new SavedLayout(1, 0, 1, 1, List.of()).resolveDraft(64, PARTS));
        assertNull(new SavedLayout(1, 1, 0, 1, oneRod).resolveDraft(64, PARTS));
        // Exceeds server maxSize (e.g. FTB Evo 2 max interior = 14)
        assertNull(new SavedLayout(15, 1, 1, 1, Collections.nCopies(15, SINGLE.id())).resolveDraft(14, PARTS));
        assertNull(new SavedLayout(1, 15, 1, 1, Collections.nCopies(15, SINGLE.id())).resolveDraft(14, PARTS));
        assertNull(new SavedLayout(1, 1, 15, 1, oneRod).resolveDraft(14, PARTS));
        // Exact upper-bound valid dimensions (64 on each axis individually & max ports).
        assertNotNull(new SavedLayout(64, 1, 1, 1, Collections.nCopies(64, SINGLE.id())).resolve(64, PARTS));
        assertNotNull(new SavedLayout(1, 64, 1, 1, Collections.nCopies(64, SINGLE.id())).resolve(64, PARTS));
        assertNotNull(new SavedLayout(1, 1, 64, 1, oneRod).resolve(64, PARTS));
        // Invalid draft propagates null through resolve().
        assertNull(new SavedLayout(0, 1, 1, 1, List.of()).resolve(64, PARTS));

        // Above 64 is allowed when server maxSize allows it, up to LIMIT=256.
        assertNotNull(new SavedLayout(65, 1, 1, 1, Collections.nCopies(65, SINGLE.id())).resolveDraft(66, PARTS));
        assertNotNull(new SavedLayout(256, 1, 1, 1, Collections.nCopies(256, SINGLE.id())).resolve(256, PARTS));
        assertNotNull(new SavedLayout(1, 256, 1, 1, Collections.nCopies(256, SINGLE.id())).resolve(256, PARTS));
        assertNotNull(new SavedLayout(1, 1, 256, 1, oneRod).resolve(256, PARTS));

        // Exceeds LIMIT=256 even if server maxSize claims 300.
        assertNull(new SavedLayout(257, 1, 1, 1, Collections.nCopies(257, SINGLE.id())).resolveDraft(300, PARTS));
        assertNull(new SavedLayout(1, 257, 1, 1, Collections.nCopies(257, SINGLE.id())).resolveDraft(300, PARTS));
        assertNull(new SavedLayout(1, 1, 257, 1, oneRod).resolveDraft(300, PARTS));
        // Ports bounds: 1x1x1 allows max 3 ports
        assertNull(new SavedLayout(1, 1, 1, 0, oneRod).resolveDraft(64, PARTS));
        assertNotNull(new SavedLayout(1, 1, 1, 3, oneRod).resolveDraft(64, PARTS));
        assertNull(new SavedLayout(1, 1, 1, 4, oneRod).resolveDraft(64, PARTS));
        // Cell count mismatch
        assertNull(new SavedLayout(2, 2, 1, 1, List.of(SINGLE.id(), "", "")).resolveDraft(64, PARTS));
        assertNull(new SavedLayout(2, 2, 1, 1, List.of(SINGLE.id(), "", "", "", "")).resolveDraft(64, PARTS));
        // Unknown or null part id
        assertNull(new SavedLayout(1, 1, 1, 1, List.of("oritech:nonexistent_part")).resolveDraft(64, PARTS));
        var withNull = new ArrayList<String>();
        withNull.add(null);
        assertNull(new SavedLayout(1, 1, 1, 1, withNull).resolveDraft(64, PARTS));
    }

    @Test
    void defensiveCopyProtectsCellsFromExternalMutation() {
        var mutable = new ArrayList<String>(List.of(SINGLE.id(), VENT.id()));
        var plan = new SavedLayout(2, 1, 1, 1, mutable);
        mutable.set(0, "mutated");
        assertEquals(SINGLE.id(), plan.cells().get(0));
        assertTrue(new SavedLayout(1, 1, 1, 1, null).cells().isEmpty());
    }

    @Test
    void jsonCodecRoundTripsAndRejectsOutOfRangeValues() {
        var plan = new SavedLayout(2, 3, 4, 5,
                List.of(SINGLE.id(), VENT.id(), "", ABSORBER.id(), PIPE.id(), DOUBLE.id()));
        var encoded = SavedLayout.CODEC.encodeStart(JsonOps.INSTANCE, plan).getOrThrow();
        var reparsed = JsonParser.parseString(encoded.toString());
        var decoded = SavedLayout.CODEC.parse(JsonOps.INSTANCE, reparsed).getOrThrow();
        assertEquals(plan, decoded);

        // 256 passes JSON codec; 257 > LIMIT=256 fails codec validation (along with ports=0, missing field).
        var cells256 = Collections.nCopies(256, SINGLE.id());
        var bigJson = SavedLayout.CODEC.encodeStart(JsonOps.INSTANCE,
                new SavedLayout(256, 1, 1, 1, cells256)).getOrThrow();
        assertEquals(256, SavedLayout.CODEC.parse(JsonOps.INSTANCE, bigJson).getOrThrow().width());
        assertTrue(SavedLayout.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString("{\"width\":257,\"length\":1,\"height\":1,\"ports\":1,\"cells\":[\"\"]}")).isError());
        assertTrue(SavedLayout.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString("{\"width\":1,\"length\":1,\"height\":1,\"ports\":0,\"cells\":[\"\"]}")).isError());
        assertTrue(SavedLayout.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString("{\"width\":1,\"length\":1,\"height\":1}")).isError());
    }

    @Test
    void largeDesignSurvivesLocalStorage() {
        var cells = new ArrayList<String>(64 * 64);
        for (int i = 0; i < 64 * 64; i++) cells.add(i % 2 == 0 ? SINGLE.id() : VENT.id());
        var layout = new SavedLayout(64, 64, 64, ReactorLayout.maxEnergyPorts(64, 64, 64), cells);
        var saved = SavedLayout.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, layout).getOrThrow();
        assertEquals(layout, SavedLayout.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, saved).getOrThrow());
    }

    @Test
    void localStorageRejectsDamagedData() {
        var json = com.google.gson.JsonParser.parseString("{\"width\":1,\"length\":1,\"height\":1,\"ports\":0,\"cells\":[\"\"]}");
        assertTrue(SavedLayout.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, json).error().isPresent());
    }
}
