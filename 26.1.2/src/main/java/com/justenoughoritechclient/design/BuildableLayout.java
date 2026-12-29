package com.justenoughoritechclient.design;

import com.justenoughoritechclient.sim.ReactorLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

import java.util.List;
import java.util.Map;

/** Common projection and preview geometry for reactors, accelerators and steam stations. */
public interface BuildableLayout {
    String kind();

    default boolean isReactor() {
        return SavedLayout.REACTOR.equals(kind());
    }

    default boolean isAccelerator() {
        return SavedLayout.ACCELERATOR.equals(kind());
    }

    int width();
    int height();
    int length();

    int buildWidth(Rotation rotation);
    int buildLength(Rotation rotation);

    int outerWidth(Rotation rotation);
    int outerHeight();
    int outerLength(Rotation rotation);

    BlockPos buildOrigin(BlockPos corner, Direction face, Rotation rotation);
    BlockPos faceOrigin(BlockPos referencePos, Direction face, Rotation rotation);

    List<ReactorLayout.Placement> placements(Rotation rotation, Mirror mirror);
    List<ReactorLayout.Placement> previewPlacements(Rotation rotation, Mirror mirror);
    List<ReactorLayout.Placement> layerPlacements(int layer, Rotation rotation, Mirror mirror);

    Map<String, Integer> blockCounts();
    SavedLayout toSavedLayout();
}
