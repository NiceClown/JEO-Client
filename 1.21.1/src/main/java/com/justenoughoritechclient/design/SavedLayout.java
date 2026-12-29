package com.justenoughoritechclient.design;

import com.justenoughoritechclient.accel.AcceleratorLayout;
import com.justenoughoritechclient.accel.AcceleratorParts;
import com.justenoughoritechclient.sim.ReactorLayout;
import com.justenoughoritechclient.sim.ReactorParts;
import com.justenoughoritechclient.steam.SteamLayout;
import com.justenoughoritechclient.steam.SteamPlant;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

public record SavedLayout(String kind, int width, int length, int height, int ports,
                            List<String> cells, List<ReactorLayout.Placement> extras) {
    public static final String STATION = "station";
    public static final String STEAM = "steam";
    public static final String REACTOR = "reactor";
    public static final String ACCELERATOR = "accelerator";
    public static final int LIMIT = 256;
    public static final int MAX_ACCEL_HEIGHT = 8;
    public static final int MAX_EXTRAS = 512;

    /** Strict whitelist of vanilla redstone & support blocks permitted in accelerator blueprints. */
    public static final Set<String> ALLOWED_ACCEL_EXTRAS = Set.of(
            "minecraft:dropper",
            "minecraft:comparator",
            "minecraft:repeater",
            "minecraft:redstone_wire",
            "minecraft:redstone_block",
            "minecraft:stone_button",
            "minecraft:smooth_stone"
    );

    private static final Codec<ReactorLayout.Placement> EXTRA_CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.intRange(0, LIMIT - 1).fieldOf("x").forGetter(ReactorLayout.Placement::x),
            Codec.intRange(0, MAX_ACCEL_HEIGHT - 1).fieldOf("y").forGetter(ReactorLayout.Placement::y),
            Codec.intRange(0, LIMIT - 1).fieldOf("z").forGetter(ReactorLayout.Placement::z),
            Codec.STRING.fieldOf("block").forGetter(ReactorLayout.Placement::blockId),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("props", Map.of())
                    .forGetter(ReactorLayout.Placement::properties)
    ).apply(i, ReactorLayout.Placement::new));

    public static final Codec<SavedLayout> CODEC = RecordCodecBuilder.<SavedLayout>create(i -> i.group(
            Codec.STRING.optionalFieldOf("kind", REACTOR).forGetter(SavedLayout::kind),
            Codec.intRange(1, LIMIT).fieldOf("width").forGetter(SavedLayout::width),
            Codec.intRange(1, LIMIT).fieldOf("length").forGetter(SavedLayout::length),
            Codec.intRange(1, LIMIT).fieldOf("height").forGetter(SavedLayout::height),
            Codec.intRange(0, ReactorLayout.maxEnergyPorts(LIMIT, LIMIT, LIMIT)).fieldOf("ports").forGetter(SavedLayout::ports),
            Codec.STRING.listOf().fieldOf("cells").forGetter(SavedLayout::cells),
            EXTRA_CODEC.listOf().optionalFieldOf("extras", List.of()).forGetter(SavedLayout::extras)
    ).apply(i, SavedLayout::new)).validate(layout -> {
        if (layout.isSteam() && layout.resolveSteam() == null) {
            return com.mojang.serialization.DataResult.error(() -> "Invalid steam station blueprint");
        }
        if (layout.isReactor() && layout.ports() < 1) {
            return com.mojang.serialization.DataResult.error(() -> "Reactor blueprint requires at least 1 energy port");
        }
        return com.mojang.serialization.DataResult.success(layout);
    });

    /** Backward-compatible 5-arg constructor for Reactor layouts. */
    public SavedLayout(int width, int length, int height, int ports, List<String> cells) {
        this(REACTOR, width, length, height, ports, cells, List.of());
    }

    /** Backward-compatible 6-arg constructor without auxiliary redstone placements. */
    public SavedLayout(String kind, int width, int length, int height, int ports, List<String> cells) {
        this(kind, width, length, height, ports, cells, List.of());
    }

    public SavedLayout {
        if (!ACCELERATOR.equals(kind) && !STEAM.equals(kind) && !STATION.equals(kind)) kind = REACTOR;
        cells = cells == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(cells));
        extras = extras == null || extras.isEmpty() ? List.of() : List.copyOf(extras);
    }

    public boolean isSteam() {
        return STEAM.equals(kind) || STATION.equals(kind);
    }

    public SteamLayout resolveSteam() {
        if (STATION.equals(kind)) {
            if (width<2 || width>SteamPlant.MAX_ENGINES || length<8 || length>41 || height!=6
                    || ports!=0 || !extras.isEmpty() || cells.size()!=width*length) return null;
            int engines = Collections.frequency(cells,com.justenoughoritechclient.network.SteamSnapshot.ENGINE);
            int boilers = Collections.frequency(cells,com.justenoughoritechclient.network.SteamSnapshot.BOILER);
            if (engines<1 || engines>SteamPlant.MAX_ENGINES || boilers<1 || boilers>SteamPlant.MAX_BOILERS)
                return null;
            var canonical = new SteamLayout(engines,boilers);
            return canonical.toSavedLayout().equals(this) ? canonical : null;
        }
        if (!isSteam() || width < 1 || width > SteamPlant.MAX_ENGINES || length != 2 || height != 2
                || ports != 0 || !extras.isEmpty() || cells.size() != width * 2) return null;
        var canonical = new SteamLayout(width);
        return canonical.toSavedLayout().equals(this) ? canonical : null;
    }

    public boolean isAccelerator() {
        return ACCELERATOR.equals(kind);
    }

    public boolean isReactor() {
        return REACTOR.equals(kind);
    }

    public static SavedLayout from(ReactorLayout layout) {
        var cells = new ArrayList<String>();
        for (int z = 0; z < layout.length(); z++)
            for (int x = 0; x < layout.width(); x++) cells.add(layout.get(x, z).id());
        return new SavedLayout(REACTOR, layout.width(), layout.length(), layout.height(), layout.energyPorts(), List.copyOf(cells));
    }

    public static SavedLayout from(AcceleratorLayout layout) {
        var cells = new ArrayList<String>(layout.width() * layout.length());
        for (int z = 0; z < layout.length(); z++)
            for (int x = 0; x < layout.width(); x++) cells.add(layout.get(x, z).cellId());
        return new SavedLayout(ACCELERATOR, layout.width(), layout.length(), layout.height(), 0,
                List.copyOf(cells), layout.extraPlacements());
    }

    public BuildableLayout resolveBuildable(int maxReactorSize) {
        if (isSteam()) return resolveSteam();
        return isAccelerator() ? resolveAccelerator() : resolve(maxReactorSize);
    }

    public BuildableLayout resolveBuildableDraft(int maxReactorSize) {
        if (isSteam()) return resolveSteam();
        return isAccelerator() ? resolveAcceleratorDraft() : resolveDraft(maxReactorSize);
    }

    public AcceleratorLayout resolveAccelerator() {
        var layout = resolveAcceleratorDraft();
        return layout != null && layout.validationErrors().isEmpty() ? layout : null;
    }

    public AcceleratorLayout resolveAcceleratorDraft() {
        if (!isAccelerator() || width < 1 || length < 1 || height < 1 || height > MAX_ACCEL_HEIGHT
                || width > AcceleratorLayout.MAX_DIM || length > AcceleratorLayout.MAX_DIM
                || cells.size() != width * length || extras.size() > MAX_EXTRAS) {
            return null;
        }
        var layout = new AcceleratorLayout(width, length);
        for (int z = 0; z < length; z++) {
            for (int x = 0; x < width; x++) {
                String id = cells.get(z * width + x);
                AcceleratorParts.Kind k = AcceleratorParts.Kind.fromCellId(id);
                if (k == null) return null;
                layout.set(x, z, k);
            }
        }
        if (!extras.isEmpty()) {
            for (var extra : extras) {
                if (extra == null || !ALLOWED_ACCEL_EXTRAS.contains(extra.blockId())) return null;
                if (extra.x() < 0 || extra.x() >= width || extra.y() < 0 || extra.y() >= height
                        || extra.z() < 0 || extra.z() >= length) {
                    return null;
                }
                if (extra.y() == 0 && layout.get(extra.x(), extra.z()) != AcceleratorParts.Kind.EMPTY) {
                    return null;
                }
            }
            layout.setExtraPlacements(extras);
        }
        return layout;
    }

    public ReactorLayout resolve(int maxSize) {
        return resolve(maxSize, discoveredParts());
    }

    ReactorLayout resolve(int maxSize, Map<String, ReactorParts.Part> parts) {
        var layout = resolveDraft(maxSize, parts);
        return layout != null && layout.validationErrors(Math.min(maxSize, LIMIT)).isEmpty() ? layout : null;
    }

    public ReactorLayout resolveDraft(int maxSize) {
        return resolveDraft(maxSize, discoveredParts());
    }

    ReactorLayout resolveDraft(int maxSize, Map<String, ReactorParts.Part> parts) {
        if (!isReactor()) return null;
        int limit = Math.min(maxSize, LIMIT);
        if (width < 1 || length < 1 || height < 1 || width > limit || length > limit || height > limit
                || ports < 1 || ports > ReactorLayout.maxEnergyPorts(width, length, height)
                || cells.size() != width * length) return null;
        var layout = new ReactorLayout();
        layout.resize(width, length, limit);
        layout.setHeight(height, limit);
        layout.setEnergyPorts(ports);
        for (int z = 0; z < length; z++) for (int x = 0; x < width; x++) {
            String cellId = cells.get(z * width + x);
            var part = cellId == null ? null : parts.get(cellId);
            if (part == null) return null;
            layout.set(x, z, part);
        }
        return layout;
    }

    private static Map<String, ReactorParts.Part> discoveredParts() {
        return ReactorParts.discover().stream().collect(Collectors.toMap(ReactorParts.Part::id, Function.identity()));
    }
}
