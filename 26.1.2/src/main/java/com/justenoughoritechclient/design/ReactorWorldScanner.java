package com.justenoughoritechclient.design;

import com.justenoughoritechclient.sim.ReactorDoctor;
import com.justenoughoritechclient.sim.ReactorLayout;
import com.justenoughoritechclient.sim.ReactorParts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import com.justenoughoritechclient.sim.ReactorDoctor.Finding;
import java.util.List;
import java.util.IdentityHashMap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Scans an existing Oritech multiblock reactor in the world into a {@link ReactorLayout}. */
public final class ReactorWorldScanner {
    private static final String REDSTONE_PORT = "oritech:reactor_redstone_port";
    private static final Set<String> SHELL_BLOCKS = Set.of(
            ReactorLayout.WALL,
            ReactorLayout.CONTROLLER,
            ReactorLayout.ENERGY_PORT,
            ReactorLayout.FUEL_PORT,
            ReactorLayout.COOLANT_PORT,
            REDSTONE_PORT
    );

    public record ScanResult(ReactorLayout layout, BlockPos origin, BlockPos controllerPos, int energyPorts) {}

    private ReactorWorldScanner() {}

    public record Inspection(Optional<ScanResult> result, List<Finding> issues) {
        public Inspection { issues=List.copyOf(issues); }
    }

    private static Inspection inspect(Level level, BlockPos controller, int maxInterior) {
        var keys = new IdentityHashMap<Block,String>();
        return new ReactorInspection(pos -> {
            if (!level.hasChunkAt(pos)) return null;
            var state=level.getBlockState(pos);
            if (state.isAir()) return "";
            return keys.computeIfAbsent(state.getBlock(), b -> BuiltInRegistries.BLOCK.getKey(b).toString());
        },maxInterior,discoveredParts()).inspect(controller);
    }

    public static Optional<ScanResult> scan(Level level, BlockPos controllerPos, int maxInterior) {
        if (level == null || controllerPos == null || maxInterior < 1) return Optional.empty();
        return inspect(level,controllerPos,maxInterior).result();
    }

    public static Optional<ScanResult> scanNearPlayer(Level level, Player player, int maxInterior) {
        return inspectNearPlayer(level,player,maxInterior).result();
    }

    public static Inspection inspectNearPlayer(Level level, Player player, int maxInterior) {
        if (level == null || player == null) return new Inspection(Optional.empty(),List.of(new Finding(ReactorDoctor.Code.NO_CONTROLLER,null)));
        var hit=player.pick(10.0,0f,false);
        BlockPos target=null;
        if (hit instanceof BlockHitResult bhr && bhr.getType()==HitResult.Type.BLOCK)
            target=findControllerInRadius(level,bhr.getBlockPos(),10);
        if (target==null) target=findControllerInRadius(level,player.blockPosition(),12);
        return inspect(level,target,maxInterior);
    }

    private static BlockPos findControllerInRadius(Level level, BlockPos center, int radius) {
        var cursor = new BlockPos.MutableBlockPos();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dy = -radius; dy <= radius; dy++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (!level.hasChunkAt(cursor)) continue;
                    var key = BuiltInRegistries.BLOCK.getKey(level.getBlockState(cursor).getBlock());
                    if (key != null && ReactorLayout.CONTROLLER.equals(key.toString())) {
                        double d = center.distSqr(cursor);
                        if (d < bestDist) {
                            bestDist = d;
                            best = cursor.immutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    static Optional<ScanResult> scan(Function<BlockPos, String> blockIdAt, BlockPos controllerPos,
                                     int maxInterior, Map<String, ReactorParts.Part> parts) {
        if (blockIdAt==null || parts==null || maxInterior<1) return Optional.empty();
        return new ReactorInspection(blockIdAt,maxInterior,parts).inspect(controllerPos).result();
    }

    static boolean isShell(String id) {
        return id != null && SHELL_BLOCKS.contains(id);
    }

    private static Map<String, ReactorParts.Part> discoveredParts() {
        return ReactorParts.discover().stream().collect(Collectors.toMap(ReactorParts.Part::id, Function.identity()));
    }
}
