package com.justenoughoritechclient.design;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;

import java.util.Objects;
import java.util.Optional;

public record BlueprintData(SavedLayout layout, Optional<Anchor> anchor, String name) {
    public static final int MAX_NAME_LENGTH = 48;

    public BlueprintData {
        Objects.requireNonNull(layout, "layout");
        anchor = anchor == null ? Optional.empty() : anchor;
        name = sanitizeName(name);
    }

    public BlueprintData(SavedLayout layout, Optional<Anchor> anchor) {
        this(layout, anchor, "");
    }

    public static String sanitizeName(String raw) {
        if (raw == null || raw.isBlank()) return "";
        var sb = new StringBuilder();
        for (int i = 0; i < raw.length() && sb.length() < MAX_NAME_LENGTH; i++) {
            char ch = raw.charAt(i);
            if (!Character.isISOControl(ch)) sb.append(ch);
        }
        return sb.toString().trim();
    }

    public static final Codec<BlueprintData> CODEC = RecordCodecBuilder.create(i -> i.group(
            SavedLayout.CODEC.fieldOf("layout").forGetter(BlueprintData::layout),
            Anchor.CODEC.optionalFieldOf("anchor").forGetter(BlueprintData::anchor),
            Codec.STRING.optionalFieldOf("name", "").forGetter(BlueprintData::name)
    ).apply(i, BlueprintData::new));

    public static int rotationDegrees(Rotation rotation) {
        return switch (rotation == null ? Rotation.NONE : rotation) {
            case CLOCKWISE_90 -> 90;
            case CLOCKWISE_180 -> 180;
            case COUNTERCLOCKWISE_90 -> 270;
            case NONE -> 0;
        };
    }

    public record Anchor(ResourceLocation dimension, BlockPos origin, Rotation rotation) {
        public Anchor {
            Objects.requireNonNull(dimension, "dimension");
            Objects.requireNonNull(origin, "origin");
            rotation = rotation == null ? Rotation.NONE : rotation;
        }

        public static final Codec<Anchor> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("dimension").forGetter(Anchor::dimension),
                BlockPos.CODEC.fieldOf("origin").forGetter(Anchor::origin),
                Rotation.CODEC.fieldOf("rotation").forGetter(Anchor::rotation)
        ).apply(i, Anchor::new));
    }
}
