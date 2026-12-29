package com.justenoughoritechclient.design;

import com.justenoughoritechclient.client.ProjectionController;
import com.justenoughoritechclient.sim.ReactorConfig;
import com.justenoughoritechclient.sim.ReactorInputs;
import com.justenoughoritechclient.sim.ReactorLayout;
import com.justenoughoritechclient.sim.ReactorParts;
import com.justenoughoritechclient.sim.ReactorSimulation;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlueprintUseAndSliceTest {
    @Test
    void clampSliceEnforcesZeroToMaxLayerBounds() {
        assertEquals(0, ProjectionController.clampSlice(-5, 4));
        assertEquals(0, ProjectionController.clampSlice(0, 4));
        assertEquals(2, ProjectionController.clampSlice(2, 4));
        assertEquals(4, ProjectionController.clampSlice(4, 4));
        assertEquals(4, ProjectionController.clampSlice(9, 4));
        assertEquals(0, ProjectionController.clampSlice(3, 0));
        assertEquals(0, ProjectionController.clampSlice(3, -2));
    }

    @Test
    void nextIncompleteLayerStaysAdvancesWrapsAndHandlesAllComplete() {
        // Stays on current layer if still incomplete
        assertEquals(1, ProjectionController.nextIncompleteLayer(1, 5, y -> Set.of(1, 3).contains(y)));

        // Snaps from 0 to lowest incomplete layer on toggle ON
        assertEquals(2, ProjectionController.nextIncompleteLayer(0, 5, y -> Set.of(2, 4).contains(y)));

        // Auto-advances upward to next incomplete layer when current layer finishes
        assertEquals(4, ProjectionController.nextIncompleteLayer(2, 5, y -> Set.of(0, 4).contains(y)));

        // Wraps around to lower incomplete layer if all higher layers are already complete
        assertEquals(1, ProjectionController.nextIncompleteLayer(4, 5, y -> Set.of(1, 2).contains(y)));

        // Stays on clamped current layer when every layer is complete
        assertEquals(3, ProjectionController.nextIncompleteLayer(3, 5, y -> false));
        assertEquals(5, ProjectionController.nextIncompleteLayer(9, 5, y -> false));
        assertEquals(0, ProjectionController.nextIncompleteLayer(-2, 5, y -> false));

        // Null predicate / non-positive maxLayer are safe
        assertEquals(2, ProjectionController.nextIncompleteLayer(2, 5, null));
        assertEquals(0, ProjectionController.nextIncompleteLayer(2, 0, y -> true));
    }
}
