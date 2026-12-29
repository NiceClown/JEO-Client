package com.justenoughoritechclient.network;

import com.justenoughoritechclient.accel.AcceleratorConfig;

import java.util.List;

public record ReactorConfigPayload(
        String oritechVersion,
        boolean compatible,
        boolean reactorPhysicsVerified,
        int maxSize,
        int rfPerPulse,
        int absorberRate,
        int ventBaseRate,
        int ventRelativeRate,
        int maxHeat,
        int maxUnstableTicks,
        int outputPerPort,
        boolean safeMode,
        int safeModeCooldown,
        List<FuelOption> fuels,
        List<String> coolants,
        String compatibilityIssue,
        boolean acceleratorCompatible,
        boolean acceleratorPhysicsVerified,
        String acceleratorIssue,
        AcceleratorConfig acceleratorConfig,
        List<CollisionRecipe> collisionRecipes
) {
    static final int MAX_RESOURCES = 4096;
    static final int MAX_INGREDIENT_OPTIONS = 256;
    static final int MAX_VERSION_LENGTH = 64;
    static final int MAX_STRING_LENGTH = 256;

    public record FuelOption(String itemId, int duration) {
        public FuelOption {
            itemId = itemId == null ? "" : itemId;
        }
    }

    public record CollisionRecipe(
            String recipeId,
            List<String> inputAIds,
            List<String> inputBIds,
            String outputId,
            int outputCount,
            int energyJoules
    ) {
        public CollisionRecipe {
            recipeId = recipeId == null ? "" : recipeId;
            inputAIds = inputAIds == null ? List.of() : List.copyOf(inputAIds);
            inputBIds = inputBIds == null ? List.of() : List.copyOf(inputBIds);
            outputId = outputId == null ? "" : outputId;
            outputCount = Math.max(1, outputCount);
            energyJoules = Math.max(1, energyJoules);
        }
    }

    /** Convenience 15-arg constructor preserving reactor-only test signatures. */
    public ReactorConfigPayload(
            String oritechVersion, boolean compatible,
            int maxSize, int rfPerPulse, int absorberRate,
            int ventBaseRate, int ventRelativeRate, int maxHeat,
            int maxUnstableTicks, int outputPerPort,
            boolean safeMode, int safeModeCooldown,
            List<FuelOption> fuels, List<String> coolants,
            String compatibilityIssue
    ) {
        this(oritechVersion, compatible, compatible, maxSize, rfPerPulse, absorberRate,
                ventBaseRate, ventRelativeRate, maxHeat, maxUnstableTicks, outputPerPort,
                safeMode, safeModeCooldown, fuels, coolants, compatibilityIssue,
                false, false, "", AcceleratorConfig.DEFAULT, List.of());
    }

    public ReactorConfigPayload {
        oritechVersion = oritechVersion == null ? "unknown" : oritechVersion;
        fuels = fuels == null ? List.of() : List.copyOf(fuels);
        coolants = coolants == null ? List.of() : List.copyOf(coolants);
        compatibilityIssue = compatibilityIssue == null ? "" : compatibilityIssue;
        acceleratorIssue = acceleratorIssue == null ? "" : acceleratorIssue;
        acceleratorConfig = acceleratorConfig == null ? AcceleratorConfig.DEFAULT : acceleratorConfig;
        collisionRecipes = collisionRecipes == null ? List.of() : List.copyOf(collisionRecipes);
    }
}
