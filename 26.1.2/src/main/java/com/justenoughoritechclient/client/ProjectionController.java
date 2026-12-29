package com.justenoughoritechclient.client;

import com.justenoughoritechclient.accel.AcceleratorLayout;
import com.justenoughoritechclient.accel.AcceleratorParts;
import com.justenoughoritechclient.compat.jei.JEIPlugin;
import com.justenoughoritechclient.design.BlueprintData;
import com.justenoughoritechclient.design.BuildableLayout;
import com.justenoughoritechclient.design.BuildInspection;
import com.justenoughoritechclient.design.PlacementStates;
import com.justenoughoritechclient.sim.ReactorLayout;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import com.justenoughoritechclient.network.SteamSnapshot;
import com.justenoughoritechclient.steam.SteamLayout;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntPredicate;

import static com.justenoughoritechclient.client.SimulatorWidget.tr;

@EventBusSubscriber(modid = "just_enough_oritech_client", value = Dist.CLIENT)
public final class ProjectionController {
    private static RenderType projectionLines;
    private static final int GHOST_LIMIT = 4_096;
    private static final int OUTLINE_LIMIT = 12_000;

    private record GhostBlock(ReactorLayout.Placement placement, BlockState state, int alphaTint, double distSq) {}

    private static KeyMapping lockKey, cancelKey, rotateKey, openKey, sliceKey;
    private static boolean active, locked;
    private static boolean manualAcceleratorMode;
    private static SteamLayout manualSteam;
    private static BlockHitResult lockedHit;
    private static Rotation rotation = Rotation.NONE;
    private static Rotation previewRotation;
    private static Mirror previewMirror;
    private static ClientLevel world;
    private static ClientLevel diagnosticWorld;
    private static BlockPos diagnosticPos;
    private static int diagnosticTicks;

    static void markDiagnostic(BlockPos pos) {
        var mc=Minecraft.getInstance();
        diagnosticPos=pos;
        diagnosticWorld=pos==null ? null : mc.level;
        diagnosticTicks=20*30;
        if (pos!=null) mc.setScreen(null);
    }
    private static BuildableLayout preview;
    private static BuildableLayout lastActiveLayout;
    private static List<ReactorLayout.Placement> placements = List.of();
    private static int revision = -1;
    private static BuildInspection manualInspection;
    private static boolean finishedInspection;
    private static long nextInspection;
    private static boolean sliceMode;
    private static int sliceY;
    private static int sliceRemaining = -1;
    private static boolean sliceAllowAutoAdvance;
    private static List<ReactorLayout.Placement> sliceCache = List.of();
    private static BuildableLayout sliceCacheLayout;
    private static int sliceCacheRevision = -1;
    private static int sliceCacheY = -1;
    private static Rotation sliceCacheRotation;
    private static Mirror sliceCacheMirror;
    private ProjectionController() {}

    private static RenderType projectionLines() {
        if (projectionLines == null) {
            projectionLines = RenderType.create("just_enough_oritech_client_projection",
                    RenderSetup.builder(RenderPipelines.LINES_TRANSLUCENT)
                            .setOutputTarget(OutputTarget.MAIN_TARGET).createRenderSetup());
        }
        return projectionLines;
    }

    public static int clampSlice(int y, int maxLayer) {
        return maxLayer <= 0 ? 0 : Math.clamp(y, 0, maxLayer);
    }

    public static int nextIncompleteLayer(int currentY, int maxLayer, IntPredicate hasMissing) {
        if (maxLayer <= 0) return 0;
        int clamped = clampSlice(currentY, maxLayer);
        if (hasMissing == null || hasMissing.test(clamped)) return clamped;
        for (int y = clamped + 1; y <= maxLayer; y++) {
            if (hasMissing.test(y)) return y;
        }
        for (int y = 0; y < clamped; y++) {
            if (hasMissing.test(y)) return y;
        }
        return clamped;
    }

    /** GLFW can return a Cyrillic letter even when Minecraft is using English. Keep remaps and chords. */
    private static Component keyHint(KeyMapping mapping) {
        var label = mapping.getTranslatedKeyMessage();
        var key = mapping.getKey();
        int code = key.getValue();
        if (code >= GLFW.GLFW_KEY_A && code <= GLFW.GLFW_KEY_Z
                && key.getType() == com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM
                && Minecraft.getInstance().getLanguageManager().getSelected().startsWith("en_")) {
            var text = label.getString();
            if (text.length() == 1 && text.charAt(0) > 127)
                return Component.literal(String.valueOf((char)code));
        }
        return label;
    }

    public static void registerKeys(RegisterKeyMappingsEvent event) {
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("just_enough_oritech_client", "main"));
        event.registerCategory(category);
        lockKey = register(event, "lock_projection", GLFW.GLFW_KEY_Y, category);
        cancelKey = register(event, "cancel_projection", GLFW.GLFW_KEY_N, category);
        rotateKey = register(event, "rotate_projection", GLFW.GLFW_KEY_R, category);
        openKey = register(event, "open_simulator", GLFW.GLFW_KEY_K, category);
        sliceKey = register(event, "projection_layer", GLFW.GLFW_KEY_V, category);
    }

    private static KeyMapping register(RegisterKeyMappingsEvent event, String name, int key, KeyMapping.Category category) {
        var mapping = new KeyMapping("key.just_enough_oritech_client." + name, InputConstants.Type.KEYSYM, key, category);
        event.register(mapping);
        return mapping;
    }

    public static void begin() {
        begin(true, false);
    }

    public static void beginAccelerator() {
        begin(true, true);
    }

    static void beginSteam(SteamLayout row) {
        begin(true, false);
        if (active) manualSteam = row;
    }

    static SteamLayout steamPreview() {
        return active && activeLayout() instanceof SteamLayout row ? row : null;
    }

    static int steamPreviewCount() {
        var row = steamPreview();
        return row == null ? 0 : row.engines();
    }

    private static void begin(boolean closeScreen, boolean accelerator) {
        var client = Minecraft.getInstance();
        if (client.level == null) return;
        world = client.level;
        active = true;
        manualSteam = null;
        manualAcceleratorMode = accelerator;
        locked = false;
        lockedHit = null;
        rotation = Rotation.NONE;
        preview = null;
        lastActiveLayout = null;
        previewMirror = null;
        manualInspection = null;
        resetSliceState();
        drainKey(lockKey);
        drainKey(cancelKey);
        drainKey(rotateKey);
        drainKey(sliceKey);
        if (closeScreen) client.setScreen(null);
    }

    private static void drainKey(KeyMapping mapping) {
        if (mapping == null) return;
        while (mapping.consumeClick()) {}
    }

    public static Optional<BlueprintData.Anchor> lockedAnchor() {
        return lockedAnchorFor(false);
    }

    public static Optional<BlueprintData.Anchor> lockedAnchorFor(boolean accelerator) {
        if (!active || !locked || world == null
                || manualSteam != null || manualAcceleratorMode != accelerator) {
            return Optional.empty();
        }
        BuildableLayout layout = accelerator ? AcceleratorWorkbench.INSTANCE.layout : Workbench.INSTANCE.layout;
        BlockPos origin;
        if (lockedHit != null) {
            origin = layout.buildOrigin(
                    lockedHit.getBlockPos().relative(lockedHit.getDirection()),
                    lockedHit.getDirection(),
                    rotation);
        } else {
            return Optional.empty();
        }
        return Optional.of(new BlueprintData.Anchor(world.dimension().identifier(), origin, rotation));
    }

    public static void clearLockedAnchor() {
        clear();
    }

    private static boolean steamSelected(Minecraft client) {
        var hit = aimedFace();
        if (hit != null && client.level != null) {
            var block = client.level.getBlockState(hit.getBlockPos()).getBlock();
            if (steamPart(BuiltInRegistries.BLOCK.getKey(block).toString())) return true;
        }
        return client.player != null && steamPart(BuiltInRegistries.ITEM
                .getKey(client.player.getMainHandItem().getItem()).toString());
    }

    private static boolean steamPart(String id) {
        return SteamSnapshot.ENGINE.equals(id) || SteamSnapshot.BOILER.equals(id);
    }

    private static BlockHitResult aimedFace() {
        var target = Minecraft.getInstance().hitResult;
        return target instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    private static BlockPos manualOrigin(BuildableLayout layout) {
        var hit = locked ? lockedHit : aimedFace();
        return hit == null ? null : layout.buildOrigin(hit.getBlockPos().relative(hit.getDirection()), hit.getDirection(), rotation);
    }

    public static boolean handleProjectionKey(KeyEvent key, int action) {
        var mc = Minecraft.getInstance();
        if (diagnosticPos!=null && mc.screen==null && cancelKey!=null && cancelKey.matches(key)) {
            if (action==GLFW.GLFW_PRESS) markDiagnostic(null);
            return true;
        }
        if (!active || mc.level != world || mc.screen != null || lockKey == null || cancelKey == null) return false;
        boolean confirm = lockKey.matches(key);
        boolean cancel = cancelKey.matches(key);
        boolean rotate = !locked && rotateKey != null && rotateKey.matches(key);
        boolean toggleSlice = sliceKey != null && sliceKey.matches(key);
        boolean stepDown = !toggleSlice && sliceMode && key.key() == GLFW.GLFW_KEY_LEFT_BRACKET;
        boolean stepUp = !toggleSlice && sliceMode && key.key() == GLFW.GLFW_KEY_RIGHT_BRACKET;
        if (!confirm && !cancel && !rotate && !toggleSlice && !stepDown && !stepUp) return false;
        if (action == GLFW.GLFW_PRESS) {
            if (cancel) clear();
            else if (confirm) lock();
            else if (rotate) rotate();
            else if (toggleSlice) toggleSlice();
            else if (stepDown) stepSlice(-1);
            else stepSlice(1);
        } else if (action == GLFW.GLFW_REPEAT && (stepDown || stepUp)) {
            stepSlice(stepDown ? -1 : 1);
        }
        return action != GLFW.GLFW_RELEASE;
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        var mc = Minecraft.getInstance();
        if (!active || !sliceMode || mc.level != world || mc.screen != null || !mc.hasAltDown()) return;
        double dy = event.getScrollDeltaY();
        if (dy == 0.0) return;
        stepSlice(dy > 0 ? 1 : -1);
        event.setCanceled(true);
    }

    private static void lock() {
        var hit = aimedFace();
        if (hit == null) return;
        lockedHit = hit;
        locked = true;
    }

    private static void rotate() {
        rotation = rotation.getRotated(Rotation.CLOCKWISE_90);
    }

    private static void resetSliceState() {
        sliceMode = false;
        sliceY = 0;
        sliceRemaining = -1;
        sliceAllowAutoAdvance = false;
        invalidateSliceCache();
    }

    private static void invalidateSliceCache() {
        sliceCache = List.of();
        sliceCacheLayout = null;
        sliceCacheRevision = -1;
        sliceCacheY = -1;
        sliceCacheRotation = null;
        sliceCacheMirror = null;
    }

    private static void toggleSlice() {
        var selected = activeLayout();
        if (selected == null || selected.outerHeight() <= 1) return;
        if (sliceMode) {
            resetSliceState();
            return;
        }
        refreshManualPlacements();
        sliceMode = true;
        int maxLayer = selected.outerHeight() - 1;
        var anchor = activeAnchor(selected);
        var rot = activeRotation();
        var mir = activeMirror();
        var blocks = activeBlocks();
        if (anchor != null && world != null) {
            var blockCache = new HashMap<String, Block>();
            sliceY = nextIncompleteLayer(0, maxLayer,
                    y -> hasMissingOnLayer(world, anchor, selected, blocks, y, rot, mir, blockCache));
            sliceRemaining = countMissingOnLayer(world, anchor, selected, blocks, sliceY, rot, mir, blockCache);
            sliceAllowAutoAdvance = sliceRemaining > 0;
        } else {
            sliceY = 0;
            sliceRemaining = slicePlacementsFor(selected, blocks, 0, rot, mir).size();
            sliceAllowAutoAdvance = true;
        }
    }

    private static void stepSlice(int delta) {
        var selected = activeLayout();
        if (!sliceMode || selected == null) return;
        int maxLayer = selected.outerHeight() - 1;
        int next = clampSlice(sliceY + delta, maxLayer);
        if (next == sliceY) return;
        sliceY = next;
        sliceAllowAutoAdvance = false;
        var anchor = activeAnchor(selected);
        var rot = activeRotation();
        var mir = activeMirror();
        var blocks = activeBlocks();
        if (anchor != null && world != null) {
            sliceRemaining = countMissingOnLayer(world, anchor, selected, blocks, sliceY, rot, mir, new HashMap<>());
            if (sliceRemaining > 0) sliceAllowAutoAdvance = true;
        } else {
            sliceRemaining = slicePlacementsFor(selected, blocks, sliceY, rot, mir).size();
        }
    }

    public static void clear() {
        active = locked = false;
        manualSteam = null;
        manualAcceleratorMode = false;
        lockedHit = null;
        preview = null;
        lastActiveLayout = null;
        placements = List.of();
        previewRotation = null;
        previewMirror = null;
        revision = -1;
        manualInspection = null;
        finishedInspection = false;
        nextInspection = 0;
        resetSliceState();
    }

    /** Drop every preview derived from the previous server session, e.g. on disconnect. */
    static void onDisconnect() {
        clear();
        world = null;
        rotation = Rotation.NONE;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        if (diagnosticPos!=null) {
            if (client.level!=diagnosticWorld || --diagnosticTicks<=0 || (cancelKey!=null && cancelKey.consumeClick())) {
                markDiagnostic(null);
            } else if (client.screen==null && client.gui!=null && cancelKey!=null) {
                client.gui.setOverlayMessage(tr("doctor.marker",diagnosticPos.toShortString(),
                        keyHint(cancelKey)),false);
            }
        }
        if (openKey != null && openKey.consumeClick() && client.level != null) {
            if (steamPreviewCount() > 0 || (!active && steamSelected(client))) JEIPlugin.openSteamStation();
            else if (active && manualAcceleratorMode) JEIPlugin.openAcceleratorSimulator();
            else JEIPlugin.openSimulator();
        }
        boolean requestedRotation = rotateKey != null && rotateKey.consumeClick();
        if (!active) return;
        if (client.level != world) {
            clear();
            return;
        }
        if (cancelKey != null && cancelKey.consumeClick()) clear();
        if (active && lockKey != null && lockKey.consumeClick()) lock();
        if (active && !locked && client.screen == null && requestedRotation) rotate();
        if (active && client.screen == null && sliceKey != null && sliceKey.consumeClick()) toggleSlice();
        if (active) inspectManual(client.level);

        var selected = active ? activeLayout() : null;
        if (active && selected != null) {
            if (lastActiveLayout != null && selected != lastActiveLayout) {
                resetSliceState();
            }
            lastActiveLayout = selected;
            var anchor = activeAnchor(selected);
            if (sliceMode) syncSlice(client.level, selected, anchor);
        }

        if (active && client.screen == null && client.gui != null && lockKey != null && cancelKey != null && rotateKey != null) {
            if (sliceMode && selected != null && sliceKey != null) {
                client.gui.setOverlayMessage(tr("projection_slice_hud",
                        sliceY + 1, selected.outerHeight(), Math.max(0, sliceRemaining),
                        keyHint(sliceKey), keyHint(cancelKey)), false);
            } else if (!locked) {
                var msg = tr("aim", keyHint(rotateKey),
                        keyHint(lockKey), keyHint(cancelKey));
                if (sliceKey != null && selected != null && selected.outerHeight() > 1) {
                    msg = msg.copy().append(Component.literal(" | "))
                            .append(tr("projection_slice_hint", keyHint(sliceKey)));
                }
                client.gui.setOverlayMessage(msg, false);
            } else if (openKey != null) {
                var msg = tr("aim_locked",
                        keyHint(openKey), keyHint(cancelKey));
                if (sliceKey != null && selected != null && selected.outerHeight() > 1) {
                    msg = msg.copy().append(Component.literal(" | "))
                            .append(tr("projection_slice_hint", keyHint(sliceKey)));
                }
                client.gui.setOverlayMessage(msg, false);
            }
        }
    }

    private static BuildableLayout activeLayout() {
        return manualLayout();
    }

    private static BlockPos activeAnchor(BuildableLayout selected) {
        return manualOrigin(selected);
    }

    private static Rotation activeRotation() {
        return rotation;
    }

    private static Mirror activeMirror() {
        return manualMirror();
    }

    private static List<ReactorLayout.Placement> activeBlocks() {
        return placements;
    }

    private static BuildableLayout manualLayout() {
        if (manualSteam != null) return manualSteam;
        return manualAcceleratorMode ? AcceleratorWorkbench.INSTANCE.layout : Workbench.INSTANCE.layout;
    }

    private static Mirror manualMirror() {
        return Mirror.NONE;
    }

    private static void inspectManual(ClientLevel level) {
        var layout = manualLayout();
        if (layout == null) {
            manualInspection = null;
            return;
        }
        refreshManualPlacements();
        var origin = manualOrigin(layout);
        if (origin == null) {
            manualInspection = null;
            return;
        }
        if (manualInspection == null || !origin.equals(manualInspection.origin())
                || (finishedInspection && level.getGameTime() >= nextInspection)) {
            manualInspection = new BuildInspection(placements, origin, 0);
            finishedInspection = false;
        }
        if (!finishedInspection && manualInspection.scan(level, 2048, true)) {
            finishedInspection = true;
            nextInspection = level.getGameTime() + 10;
        }
    }

    private static void refreshManualPlacements() {
        var layout = manualLayout();
        var mirror = manualMirror();
        int rev = manualSteam != null ? 0
                : (manualAcceleratorMode ? AcceleratorWorkbench.INSTANCE.revision() : Workbench.INSTANCE.revision());
        if (preview == layout && revision == rev && previewRotation == rotation && previewMirror == mirror) return;
        boolean layoutChanged = preview != null && (preview != layout || revision != rev);
        preview = layout;
        revision = rev;
        previewRotation = rotation;
        previewMirror = mirror;
        if (layoutChanged) {
            resetSliceState();
        } else {
            invalidateSliceCache();
        }
        if (layout == null) {
            placements = List.of();
        } else {
            long outerVol = (long) layout.outerWidth(rotation) * layout.outerHeight() * layout.outerLength(rotation);
            placements = outerVol > OUTLINE_LIMIT ? List.of() : layout.placements(rotation, mirror);
        }
        manualInspection = null;
    }

    private static List<ReactorLayout.Placement> slicePlacementsFor(BuildableLayout selected,
                                                                    List<ReactorLayout.Placement> blocks,
                                                                    int targetY, Rotation rot, Mirror mir) {
        int rev = revision;
        if (sliceCacheLayout == selected && sliceCacheRevision == rev && sliceCacheY == targetY
                && sliceCacheRotation == rot && sliceCacheMirror == mir) {
            return sliceCache;
        }
        List<ReactorLayout.Placement> result;
        if (!blocks.isEmpty() && blocks.size() <= OUTLINE_LIMIT) {
            var filtered = new ArrayList<ReactorLayout.Placement>();
            for (var block : blocks) {
                if (block.y() == targetY) filtered.add(block);
            }
            result = List.copyOf(filtered);
        } else {
            long layerArea = (long) selected.outerWidth(rot) * selected.outerLength(rot);
            result = layerArea > OUTLINE_LIMIT ? List.of() : selected.layerPlacements(targetY, rot, mir);
        }
        sliceCacheLayout = selected;
        sliceCacheRevision = rev;
        sliceCacheY = targetY;
        sliceCacheRotation = rot;
        sliceCacheMirror = mir;
        sliceCache = result;
        return result;
    }

    private static boolean isMissingAt(ClientLevel level, BlockPos anchor, ReactorLayout.Placement block,
                                       BlockPos.MutableBlockPos cursor, Map<String, Block> blockCache) {
        cursor.set(anchor.getX() + block.x(), anchor.getY() + block.y(), anchor.getZ() + block.z());
        var expected = blockCache.computeIfAbsent(block.blockId(), id -> {
            var parsed = Identifier.tryParse(id);
            return parsed == null ? null : BuiltInRegistries.BLOCK.getValue(parsed);
        });
        if (expected == null) return false;
        if (!level.hasChunkAt(cursor)) return true;
        return !PlacementStates.matchesWorldState(level.getBlockState(cursor), expected, block);
    }

    private static boolean hasMissingOnLayer(ClientLevel level, BlockPos anchor, BuildableLayout selected,
                                             List<ReactorLayout.Placement> blocks, int targetY,
                                             Rotation rot, Mirror mir, Map<String, Block> blockCache) {
        var cursor = new BlockPos.MutableBlockPos();
        if (!blocks.isEmpty() && blocks.size() <= OUTLINE_LIMIT) {
            for (var block : blocks) {
                if (block.y() == targetY && isMissingAt(level, anchor, block, cursor, blockCache)) return true;
            }
            return false;
        }
        long layerArea = (long) selected.outerWidth(rot) * selected.outerLength(rot);
        if (layerArea > OUTLINE_LIMIT) return false;
        for (var block : selected.layerPlacements(targetY, rot, mir)) {
            if (isMissingAt(level, anchor, block, cursor, blockCache)) return true;
        }
        return false;
    }

    private static int countMissingOnLayer(ClientLevel level, BlockPos anchor, BuildableLayout selected,
                                           List<ReactorLayout.Placement> blocks, int targetY,
                                           Rotation rot, Mirror mir, Map<String, Block> blockCache) {
        var cursor = new BlockPos.MutableBlockPos();
        int missing = 0;
        for (var block : slicePlacementsFor(selected, blocks, targetY, rot, mir)) {
            if (isMissingAt(level, anchor, block, cursor, blockCache)) missing++;
        }
        return missing;
    }

    private static void syncSlice(ClientLevel level, BuildableLayout selected, BlockPos anchor) {
        int maxLayer = selected.outerHeight() - 1;
        sliceY = clampSlice(sliceY, maxLayer);
        var rot = activeRotation();
        var mir = activeMirror();
        var blocks = activeBlocks();
        if (anchor == null) {
            sliceRemaining = slicePlacementsFor(selected, blocks, sliceY, rot, mir).size();
            return;
        }
        var blockCache = new HashMap<String, Block>();
        int missing = countMissingOnLayer(level, anchor, selected, blocks, sliceY, rot, mir, blockCache);
        if (missing > 0) {
            sliceAllowAutoAdvance = true;
            sliceRemaining = missing;
            return;
        }
        if (sliceAllowAutoAdvance) {
            int next = nextIncompleteLayer(sliceY, maxLayer,
                    y -> hasMissingOnLayer(level, anchor, selected, blocks, y, rot, mir, blockCache));
            if (next != sliceY) {
                sliceY = next;
                missing = countMissingOnLayer(level, anchor, selected, blocks, sliceY, rot, mir, blockCache);
                sliceAllowAutoAdvance = missing > 0;
            } else {
                sliceAllowAutoAdvance = false;
            }
        }
        sliceRemaining = missing;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent.AfterLevel event) {
        if (diagnosticPos!=null && diagnosticWorld!=null && diagnosticWorld==Minecraft.getInstance().level) {
            var camera=Minecraft.getInstance().gameRenderer.getMainCamera().position();
            var pose=event.getPoseStack();
            var buffers=Minecraft.getInstance().renderBuffers().bufferSource();
            pose.pushPose();
            try {
                pose.mulPose(event.getModelViewMatrix());
                pose.translate(diagnosticPos.getX()-camera.x,diagnosticPos.getY()-camera.y,diagnosticPos.getZ()-camera.z);
                var lines=AssemblyPreview.EDIT_OUTLINE;
                var out=buffers.getBuffer(lines);
                box(out,pose.last(),-.04f,-.04f,-.04f,1.04f,1.04f,1.04f,0xFFFF7141,3f);
                buffers.endBatch(lines);
            } finally {
                pose.popPose();
            }
        }
        if (!active || world == null || Minecraft.getInstance().level != world) return;
        var selected = activeLayout();
        if (selected == null) return;
        if (lastActiveLayout != null && selected != lastActiveLayout) {
            resetSliceState();
        }
        lastActiveLayout = selected;
        var anchor = activeAnchor(selected);
        if (anchor == null) return;
        refreshManualPlacements();
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        var pose = event.getPoseStack();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var selectedRotation = activeRotation();
        var selectedMirror = activeMirror();
        var blocks = activeBlocks();
        int buildWidth = selected.buildWidth(selectedRotation);
        int outerW = selected.outerWidth(selectedRotation);
        int outerH = selected.outerHeight();
        int outerL = selected.outerLength(selectedRotation);
        boolean slicing = sliceMode && outerH > 1;
        int targetSliceY = slicing ? clampSlice(sliceY, outerH - 1) : -1;
        if (slicing) sliceY = targetSliceY;
        var renderBlocks = slicing
                ? slicePlacementsFor(selected, blocks, targetSliceY, selectedRotation, selectedMirror)
                : blocks;
        long outerVol = (long) outerW * outerH * outerL;
        long layerArea = (long) outerW * outerL;
        boolean tooBigForBlocks = slicing
                ? (layerArea > OUTLINE_LIMIT || renderBlocks.size() > OUTLINE_LIMIT)
                : (outerVol > OUTLINE_LIMIT || blocks.size() > OUTLINE_LIMIT);
        var obstructions = new ArrayList<BlockPos>();
        var ghosts = new ArrayList<GhostBlock>();

        if (!tooBigForBlocks && !renderBlocks.isEmpty() && renderBlocks.size() <= GHOST_LIMIT) {
            var cursor = new BlockPos.MutableBlockPos();
            var blockCache = new HashMap<String, Block>();
            for (var block : renderBlocks) {
                cursor.set(anchor.getX() + block.x(), anchor.getY() + block.y(), anchor.getZ() + block.z());
                if (!world.hasChunkAt(cursor)) continue;
                var expected = blockCache.computeIfAbsent(block.blockId(), id -> {
                    var parsed = Identifier.tryParse(id);
                    return parsed == null ? null : BuiltInRegistries.BLOCK.getValue(parsed);
                });
                if (expected == null) continue;
                var current = world.getBlockState(cursor);
                if (PlacementStates.matchesWorldState(current, expected, block)) continue;
                if (!current.isAir() && !current.canBeReplaced() && !current.is(expected)) {
                    obstructions.add(cursor.immutable());
                }
                var modelState = PlacementStates.resolveState(expected, block, buildWidth, selected.isReactor());
                int alphaTint = ReactorLayout.WALL.equals(block.blockId()) ? 0x4CFFFFFF
                        : (ReactorLayout.CONTROLLER.equals(block.blockId())
                        || ReactorLayout.ENERGY_PORT.equals(block.blockId())
                        || ReactorLayout.FUEL_PORT.equals(block.blockId())
                        || ReactorLayout.COOLANT_PORT.equals(block.blockId())
                        || AcceleratorParts.CONTROLLER_BLOCK.equals(block.blockId())) ? 0xB8FFFFFF : 0xB0FFFFFF;
                double dx = (cursor.getX() + 0.5) - camera.x;
                double dy = (cursor.getY() + 0.5) - camera.y;
                double dz = (cursor.getZ() + 0.5) - camera.z;
                ghosts.add(new GhostBlock(block, modelState, alphaTint, dx * dx + dy * dy + dz * dz));
            }
            ghosts.sort(Comparator.comparingDouble(GhostBlock::distSq).reversed());
        }

        pose.pushPose();
        try {
            pose.mulPose(event.getModelViewMatrix());
            pose.translate(anchor.getX() - camera.x, anchor.getY() - camera.y, anchor.getZ() - camera.z);
            if (!ghosts.isEmpty()) {
                drawGhostBlocks(buffers, pose, ghosts);
            }
            var linesType = projectionLines();
            var out = buffers.getBuffer(linesType);
            if (tooBigForBlocks) {
                box(out, pose.last(), 0, 0, 0, outerW, outerH, outerL, 0x9099DDF8);
                if (selected.isReactor() && (!slicing || targetSliceY == 1)) {
                    for (var b : selected.layerPlacements(1, selectedRotation, selectedMirror)) {
                        if (ReactorLayout.CONTROLLER.equals(b.blockId())) {
                            box(out, pose.last(), b.x(), b.y(), b.z(), b.x() + 1f, b.y() + 1f, b.z() + 1f, 0xFFFFD258, 2.5f);
                            break;
                        }
                    }
                }
            } else if (renderBlocks.size() > GHOST_LIMIT) {
                drawBlocks(out, pose, renderBlocks);
            } else if (ghosts.isEmpty()) {
                box(out, pose.last(), 0, 0, 0, outerW, outerH, outerL,
                        slicing ? 0x3099DDF8 : 0x9057E09B, slicing ? 1f : 1.5f);
            } else {
                box(out, pose.last(), -0.01f, -0.01f, -0.01f, outerW + 0.01f, outerH + 0.01f,
                        outerL + 0.01f, slicing ? 0x3099DDF8 : 0x4599DDF8, 1f);
                for (var g : ghosts) {
                    if (ReactorLayout.CONTROLLER.equals(g.placement().blockId())
                            || AcceleratorParts.CONTROLLER_BLOCK.equals(g.placement().blockId())) {
                        var b = g.placement();
                        box(out, pose.last(), b.x() - 0.01f, b.y() - 0.01f, b.z() - 0.01f,
                                b.x() + 1.01f, b.y() + 1.01f, b.z() + 1.01f, 0xD0FFD258, 2f);
                    }
                }
            }
            if (slicing) {
                int frameColor = (!tooBigForBlocks && renderBlocks.size() <= GHOST_LIMIT && ghosts.isEmpty())
                        ? 0xC057E09B : 0xD05CE1E6;
                box(out, pose.last(), -0.02f, targetSliceY - 0.01f, -0.02f,
                        outerW + 0.02f, targetSliceY + 1.01f, outerL + 0.02f, frameColor, 2f);
            }
            var manualObs = (manualInspection == null || !anchor.equals(manualInspection.origin()) ? null : manualInspection.obstruction());
            if (!obstructions.isEmpty()) {
                for (var obs : obstructions) drawObstruction(out, pose, anchor, obs);
            } else if (manualObs != null && (!slicing || manualObs.getY() - anchor.getY() == targetSliceY)) {
                drawObstruction(out, pose, anchor, manualObs);
            }
            buffers.endBatch(linesType);
        } finally {
            pose.popPose();
        }
    }

    private static void drawGhostBlocks(net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,
                                        PoseStack pose, List<GhostBlock> ghosts) {
        var models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        var modelCache = new HashMap<BlockState, List<BlockStateModelPart>>();
        var ghostType = RenderTypes.entityTranslucent(TextureAtlas.LOCATION_BLOCKS);
        var output = buffers.getBuffer(ghostType);
        var quadInstance = new QuadInstance();
        quadInstance.setLightCoords(LightCoordsUtil.FULL_BRIGHT);
        quadInstance.setOverlayCoords(OverlayTexture.NO_OVERLAY);
        for (var entry : ghosts) {
            var b = entry.placement();
            var parts = modelCache.computeIfAbsent(entry.state(), s -> {
                var baked = new ArrayList<BlockStateModelPart>();
                models.get(s).collectParts(RandomSource.create(42), baked);
                return List.copyOf(baked);
            });
            pose.pushPose();
            pose.translate(b.x() + 0.002f, b.y() + 0.002f, b.z() + 0.002f);
            pose.scale(0.996f, 0.996f, 0.996f);
            for (var part : parts) {
                quadInstance.setColor(entry.alphaTint());
                for (var quad : part.getQuads(null)) output.putBakedQuad(pose.last(), quad, quadInstance);
                for (var face : Direction.values()) {
                    quadInstance.setColor(switch (face) {
                        case UP -> 0xFFFFFFFF;
                        case DOWN -> 0xFF999999;
                        case EAST, WEST -> 0xFFC8C8C8;
                        case NORTH, SOUTH -> 0xFFE2E2E2;
                    });
                    quadInstance.multiplyColor(entry.alphaTint());
                    for (var quad : part.getQuads(face)) output.putBakedQuad(pose.last(), quad, quadInstance);
                }
            }
            pose.popPose();
        }
        buffers.endBatch(ghostType);
    }

    private static void drawBlocks(VertexConsumer out, PoseStack pose, List<ReactorLayout.Placement> blocks) {
        for (var block : blocks) {
            int color = switch (block.blockId()) {
                case ReactorLayout.WALL -> 0x558ABAD8;
                case ReactorLayout.CONTROLLER, AcceleratorParts.CONTROLLER_BLOCK -> 0xD0FFD258;
                case ReactorLayout.ENERGY_PORT, AcceleratorParts.RING_BLOCK -> 0xD04FBAFF;
                case ReactorLayout.FUEL_PORT -> 0xD0FF9D58;
                case ReactorLayout.COOLANT_PORT, AcceleratorParts.MOTOR_BLOCK -> 0xD057D488;
                case AcceleratorParts.SENSOR_BLOCK -> 0xD08C7AFF;
                case AcceleratorParts.COLLECTOR_BLOCK -> 0xD0D95BFF;
                default -> 0xA0DEE9F0;
            };
            box(out, pose.last(), block.x() + .02f, block.y() + .02f, block.z() + .02f,
                    block.x() + .98f, block.y() + .98f, block.z() + .98f, color);
        }
    }

    private static void drawObstruction(VertexConsumer out, PoseStack pose, BlockPos origin, BlockPos obstruction) {
        int x = obstruction.getX() - origin.getX(), y = obstruction.getY() - origin.getY(), z = obstruction.getZ() - origin.getZ();
        box(out, pose.last(), x - .05f, y - .05f, z - .05f, x + 1.05f, y + 1.05f, z + 1.05f, 0xFFFF414A, 3f);
    }

    private static void box(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float xx, float yy, float zz, int color) {
        box(out, pose, x, y, z, xx, yy, zz, color, 1f);
    }

    private static void box(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float xx, float yy, float zz, int color, float width) {
        for (float a : new float[]{y, yy}) for (float b : new float[]{z, zz})
            line(out, pose, x, a, b, xx, a, b, 1, 0, 0, color, width);
        for (float a : new float[]{x, xx}) for (float b : new float[]{z, zz})
            line(out, pose, a, y, b, a, yy, b, 0, 1, 0, color, width);
        for (float a : new float[]{x, xx}) for (float b : new float[]{y, yy})
            line(out, pose, a, b, z, a, b, zz, 0, 0, 1, color, width);
    }

    private static void line(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float xx, float yy, float zz,
                             float nx, float ny, float nz, int color, float width) {
        out.addVertex(pose, x, y, z).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(width);
        out.addVertex(pose, xx, yy, zz).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(width);
    }
}
