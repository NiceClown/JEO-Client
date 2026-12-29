package com.justenoughoritechclient.design;

import com.google.gson.JsonParser;
import com.justenoughoritechclient.accel.AcceleratorConfig;
import com.justenoughoritechclient.accel.AcceleratorDesigner;
import com.justenoughoritechclient.accel.AcceleratorLayout;
import com.justenoughoritechclient.accel.AcceleratorParts;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AcceleratorDesignAndScannerTest {

    @Test
    void legacy10xSavedLayoutJsonDefaultsToReactorKind() {
        String legacyJson = """
                {
                  "width": 1,
                  "length": 1,
                  "height": 1,
                  "ports": 1,
                  "cells": ["oritech:reactor_rod"]
                }
                """;
        var parsed = SavedLayout.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(legacyJson)).result();
        assertTrue(parsed.isPresent(), "Legacy 1.0.x JSON without 'kind' must decode cleanly");
        assertEquals(SavedLayout.REACTOR, parsed.get().kind());
        assertTrue(parsed.get().isReactor());
        assertFalse(parsed.get().isAccelerator());
    }

    @Test
    void acceleratorSavedLayoutRoundTripsJsonAndNetworkBuffer() {
        var designed = AcceleratorDesigner.design(
                AcceleratorDesigner.Request.compactCollider(500), AcceleratorConfig.DEFAULT);
        SavedLayout pl = SavedLayout.from(designed.layout());
        assertTrue(pl.isAccelerator());
        assertEquals(0, pl.ports());
        assertEquals(1, pl.height());
        assertEquals(designed.layout().totalBlocks(), pl.resolveAcceleratorDraft().totalBlocks());

        // JSON round-trip
        var encoded = SavedLayout.CODEC.encodeStart(JsonOps.INSTANCE, pl).result().orElseThrow();
        var decodedJson = SavedLayout.CODEC.parse(JsonOps.INSTANCE, encoded).result().orElseThrow();
        assertEquals(pl, decodedJson);

        AcceleratorLayout resolved = decodedJson.resolveAccelerator();
        assertNotNull(resolved);
        assertEquals(designed.layout().totalBlocks(), resolved.totalBlocks());
    }

    @Test
    void placementStatesSupportsPoweredSwitchAndSymmetricAxisEquivalence() {
        // Unpowered & powered switch ring both match expected unpowered switch plan
        var expectedSwitch = Map.of("facing", "east", "bent", "2", "redstone_state", "0");
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "east", "bent", "2", "redstone_state", "0"), expectedSwitch));
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "east", "bent", "0", "redstone_state", "2"), expectedSwitch));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "west", "bent", "2", "redstone_state", "0"), expectedSwitch));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "east", "bent", "0", "redstone_state", "3"), expectedSwitch));

        // Straight ring symmetric X-axis (east == west), not Z-axis
        var expectedStraight = Map.of("facing", "east", "bent", "0", "redstone_state", "3");
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "west", "bent", "0", "redstone_state", "3"), expectedStraight));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "north", "bent", "0", "redstone_state", "3"), expectedStraight));

        // Motor symmetric perpendicular axis (north == south), not east
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.MOTOR_BLOCK,
                Map.of("facing", "south"), Map.of("facing", "north")));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.MOTOR_BLOCK,
                Map.of("facing", "east"), Map.of("facing", "north")));

        // Normal 45° bent ring requires exact facing & bent
        var expectedCorner = Map.of("facing", "east", "bent", "1", "redstone_state", "3");
        assertTrue(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK, expectedCorner, expectedCorner));
        assertFalse(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK,
                Map.of("facing", "east", "bent", "2", "redstone_state", "3"), expectedCorner));
    }

    @Test
    void poweredSwitchKeepsItsFacingAndStoresTheOriginalBend() {
        for (String bend : List.of("1", "2")) {
            var planned = Map.of("facing", "west", "bent", bend, "redstone_state", "0");
            var powered = PlacementStates.poweredSwitch(planned);
            assertEquals(Map.of("facing", "west", "bent", "0", "redstone_state", bend), powered);
            assertTrue(PlacementStates.matchesProperties(AcceleratorParts.RING_BLOCK, powered, planned));
        }
    }

    @Test
    void projectionRecognizesOrientableBlocks() {
        assertTrue(PlacementStates.isOrientableBlock(AcceleratorParts.RING_BLOCK));
        assertTrue(PlacementStates.isOrientableBlock(AcceleratorParts.MOTOR_BLOCK));
        assertFalse(PlacementStates.isOrientableBlock("minecraft:diamond_block"));
    }

    @Test
    void worldScannerReconstructsBuiltAcceleratorExactly() {
        var designed = AcceleratorDesigner.design(
                AcceleratorDesigner.Request.switchEjector(AcceleratorDesigner.GoalMode.NETHER_PORTAL, 5000, true),
                AcceleratorConfig.DEFAULT);
        var world = new HashMap<BlockPos, AcceleratorParts.Kind>();
        BlockPos origin = new BlockPos(100, 70, -50);
        BlockPos anyStart = null;
        for (int z = 0; z < designed.layout().length(); z++) {
            for (int x = 0; x < designed.layout().width(); x++) {
                var k = designed.layout().get(x, z);
                if (k == AcceleratorParts.Kind.EMPTY) continue;
                BlockPos wp = origin.offset(x, 0, z);
                world.put(wp, k);
                if (k == AcceleratorParts.Kind.CONTROLLER) anyStart = wp;
            }
        }
        assertNotNull(anyStart);

        var scannedOpt = AcceleratorWorldScanner.scan(
                pos -> world.getOrDefault(pos, AcceleratorParts.Kind.EMPTY), anyStart, 10);
        assertTrue(scannedOpt.isPresent(), "Scanner must reconstruct valid accelerator");
        var scanned = scannedOpt.get();
        assertEquals(origin, scanned.origin());
        assertEquals(designed.layout().width(), scanned.layout().width());
        assertEquals(designed.layout().length(), scanned.layout().length());
        assertEquals(designed.layout().totalBlocks(), scanned.layout().totalBlocks());
        assertEquals(1, scanned.layout().count(AcceleratorParts.Kind.SWITCH_RING));
    }

    @Test
    void plugAndPlaySavedLayoutRoundTripsRotatesSafelyAndRejectsUnsafeExtraBlocks() {
        var designed = AcceleratorDesigner.design(
                AcceleratorDesigner.Request.plugAndPlayCollider(10_000), AcceleratorConfig.DEFAULT);
        var layout = designed.layout();
        assertTrue(layout.hasRedstone());
        assertEquals(3, layout.height());

        SavedLayout pl = SavedLayout.from(layout);
        assertEquals(3, pl.height());
        assertFalse(pl.extras().isEmpty());
        assertEquals(layout.totalBlocks(), pl.resolveAcceleratorDraft().totalBlocks());

        // JSON round-trip with extras
        var encoded = SavedLayout.CODEC.encodeStart(JsonOps.INSTANCE, pl).result().orElseThrow();
        var decodedJson = SavedLayout.CODEC.parse(JsonOps.INSTANCE, encoded).result().orElseThrow();
        assertEquals(pl, decodedJson);

        AcceleratorLayout resolved = decodedJson.resolveAccelerator();
        assertNotNull(resolved);
        assertEquals(layout.totalBlocks(), resolved.totalBlocks());
        assertEquals(layout.extraPlacements(), resolved.extraPlacements());

        // Security check: non-whitelisted block ID (e.g. minecraft:bedrock) must be rejected!
        var malicious = new SavedLayout(SavedLayout.ACCELERATOR, pl.width(), pl.length(), pl.height(), 0,
                pl.cells(), java.util.List.of(new com.justenoughoritechclient.sim.ReactorLayout.Placement(0, 1, 0, "minecraft:bedrock")));
        assertNull(malicious.resolveAcceleratorDraft(), "Non-whitelisted auxiliary block must be rejected");

        // Verify support-safe build order and facing transformation across all 4 rotations + mirrors
        for (var rot : net.minecraft.world.level.block.Rotation.values()) {
            for (var mir : net.minecraft.world.level.block.Mirror.values()) {
                var placed = layout.placements(rot, mir);
                var placedSet = new java.util.HashSet<BlockPos>();
                for (var p : placed) {
                    BlockPos bp = new BlockPos(p.x(), p.y(), p.z());
                    if ("minecraft:stone_button".equals(p.blockId())) {
                        assertTrue(placedSet.contains(bp.below()),
                                "Stone button must be placed AFTER supporting Dropper below for " + rot + "/" + mir);
                    }
                    if (p.y() == 1 && ("minecraft:redstone_wire".equals(p.blockId()) || "minecraft:repeater".equals(p.blockId()))) {
                        assertTrue(placedSet.contains(bp.below()),
                                "Elevated redstone at y=1 must be placed AFTER smooth_stone below for " + rot + "/" + mir);
                    }
                    placedSet.add(bp);
                }
            }
        }

        // Verify PlacementStates redstone matching ignores dynamic wire/power/triggered flags
        assertTrue(PlacementStates.matchesProperties("minecraft:redstone_wire",
                Map.of("north", "side", "south", "none", "power", "14"), Map.of()));
        assertTrue(PlacementStates.matchesProperties("minecraft:dropper",
                Map.of("facing", "down", "triggered", "true"), Map.of("facing", "down")));
        assertFalse(PlacementStates.matchesProperties("minecraft:dropper",
                Map.of("facing", "up", "triggered", "false"), Map.of("facing", "down")));
        assertTrue(PlacementStates.matchesProperties("minecraft:comparator",
                Map.of("facing", "east", "mode", "compare", "powered", "true"),
                Map.of("facing", "east", "mode", "compare")));
        assertTrue(PlacementStates.matchesProperties("minecraft:repeater",
                Map.of("facing", "west", "delay", "1", "powered", "true", "locked", "false"),
                Map.of("facing", "west", "delay", "1")));
        assertFalse(PlacementStates.matchesProperties("minecraft:repeater",
                Map.of("facing", "west", "delay", "4", "powered", "false"),
                Map.of("facing", "west", "delay", "1")));
        assertTrue(PlacementStates.isOrientableBlock("minecraft:dropper"));
        assertTrue(PlacementStates.isOrientableBlock("minecraft:comparator"));
        assertTrue(PlacementStates.isOrientableBlock("minecraft:repeater"));
        assertTrue(PlacementStates.isOrientableBlock("minecraft:stone_button"));
    }
}
