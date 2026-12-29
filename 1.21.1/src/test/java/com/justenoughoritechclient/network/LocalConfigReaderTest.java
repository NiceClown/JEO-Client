package com.justenoughoritechclient.network;

import com.justenoughoritechclient.compat.OritechTestJar;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class LocalConfigReaderTest {

    // --- Synthetic Oritech config schema fixtures ---

    public static final class DefaultConfig {
        public static final Supplier<Integer> maxSize = () -> 64;
        public static final Supplier<Integer> rfPerPulse = () -> 64;
        public static final Supplier<Integer> absorberRate = () -> 16;
        public static final Supplier<Integer> ventBaseRate = () -> 4;
        public static final Supplier<Integer> ventRelativeRate = () -> 100;
        public static final Supplier<Integer> maxHeat = () -> 2000;
        public static final Supplier<Integer> maxUnstableTicks = () -> 600;
        public static final Supplier<Integer> reactorMaxEnergyOutput = () -> 25_000;
        public static final Supplier<Boolean> safeMode = () -> false;
        public static final Supplier<Integer> safeModeCooldown = () -> 2400;
        public static final Supplier<Integer> maxGateDist = () -> 10;
        public static final Supplier<Double> bendFactor = () -> 2.5;
        public static final Supplier<Integer> accelerationRFCost = () -> 10;
        public static final Supplier<Long> acceleratorMotorRFCapacity = () -> 5_000_000L;
        public static final Supplier<Integer> netherPortalRequiredSpeed = () -> 5000;
        public static final Supplier<Integer> endPortalRequiredSpeed = () -> 10_000;
        public static final Supplier<Integer> blackHoleRequiredSpeed = () -> 15_000;
        public static final Supplier<Integer> collectorEnergyStorage = () -> 1_000_000;
        public static final Supplier<Double> tachyonCollisionEnergyFactor = () -> 1.0;
        public static final Supplier<Integer> blackHoleTachyonEnergy = () -> 50_000;
    }

    public static final class CustomConfig {
        public static final Supplier<Integer> maxSize = () -> 16;
        public static final Supplier<Integer> rfPerPulse = () -> 38;
        public static final Supplier<Integer> absorberRate = () -> 16;
        public static final Supplier<Integer> ventBaseRate = () -> 4;
        public static final Supplier<Integer> ventRelativeRate = () -> 100;
        public static final Supplier<Integer> maxHeat = () -> 4000;
        public static final Supplier<Integer> maxUnstableTicks = () -> 400;
        public static final Supplier<Integer> reactorMaxEnergyOutput = () -> 75_000;
        public static final Supplier<Boolean> safeMode = () -> true;
        public static final Supplier<Integer> safeModeCooldown = () -> 0;
    }

    /** Simulates a non-Supplier config holder exposing only a public get() method (like custom config wrappers). */
    public interface PublicHolderContract<T> {
        T get();
    }

    public static final class ReflectiveHolder<T> {
        private final T value;
        public ReflectiveHolder(T value) { this.value = value; }
        public T get() { return value; }
    }

    /** Private non-Supplier holder implementing a public interface to verify invokePublic in value(). */
    private static final class PrivateReflectiveHolder<T> implements PublicHolderContract<T> {
        private final T value;
        PrivateReflectiveHolder(T value) { this.value = value; }
        @Override public T get() { return value; }
    }

    /** Private Supplier implementation to verify non-public Supplier classes do not fail reflective access. */
    private static final class PrivateSupplier<T> implements Supplier<T> {
        private final T value;
        PrivateSupplier(T value) { this.value = value; }
        @Override public T get() { return value; }
    }

    public static final class MixedHolderSchemaConfig {
        public static final ReflectiveHolder<Long> maxSize = new ReflectiveHolder<>(34L);
        public static final PrivateSupplier<Short> rfPerPulse = new PrivateSupplier<>((short) 64);
        public static final PrivateSupplier<Byte> absorberRate = new PrivateSupplier<>((byte) 12);
        public static final PrivateReflectiveHolder<Integer> ventBaseRate = new PrivateReflectiveHolder<>(0);
        public static final ReflectiveHolder<Integer> ventRelativeRate = new ReflectiveHolder<>(50);
        public static final ReflectiveHolder<Integer> maxHeat = new ReflectiveHolder<>(3000);
        public static final ReflectiveHolder<Integer> maxUnstableTicks = new ReflectiveHolder<>(0);
        public static final ReflectiveHolder<Long> reactorMaxEnergyOutput = new ReflectiveHolder<>(100_000L);
        public static final ReflectiveHolder<Boolean> safeMode = new ReflectiveHolder<>(true);
        public static final PrivateSupplier<Integer> safeModeCooldown = new PrivateSupplier<>(1200);
    }

    public static final class MissingFieldConfig {
        public static final Supplier<Integer> maxSize = () -> 66;
        // Intentionally missing rfPerPulse and remaining reactor fields
    }

    public static final class NullHolderConfig {
        public static final Supplier<Integer> maxSize = null;
    }

    public static final class NullValueConfig {
        public static final Supplier<Integer> maxSize = () -> null;
    }

    public static final class UnloadedNeoForgeConfig {
        public static final Supplier<Integer> maxSize = () -> {
            throw new IllegalStateException("Cannot get config value before config is loaded.");
        };
    }

    public static final class OverflowLongConfig {
        public static final Supplier<Long> maxSize = () -> (long) Integer.MAX_VALUE + 10L;
    }

    public static final class UnderflowLongConfig {
        public static final Supplier<Long> maxSize = () -> (long) Integer.MIN_VALUE - 1L;
    }

    public static final class FloatingPointConfig {
        public static final Supplier<Double> maxSize = () -> 66.5d;
    }

    public static final class ExactIntBoundsLongConfig {
        public static final Supplier<Long> maxSize = () -> (long) Integer.MAX_VALUE;
        public static final Supplier<Long> rfPerPulse = () -> (long) Integer.MAX_VALUE;
        public static final Supplier<Long> absorberRate = () -> 16L;
        public static final Supplier<Long> ventBaseRate = () -> (long) Integer.MIN_VALUE;
        public static final Supplier<Long> ventRelativeRate = () -> 100L;
        public static final Supplier<Long> maxHeat = () -> 2000L;
        public static final Supplier<Long> maxUnstableTicks = () -> 600L;
        public static final Supplier<Long> reactorMaxEnergyOutput = () -> 25_000L;
        public static final Supplier<Boolean> safeMode = () -> false;
        public static final Supplier<Long> safeModeCooldown = () -> 2400L;
    }

    public static final class NullBoolConfig {
        public static final Supplier<Integer> maxSize = () -> 66;
        public static final Supplier<Integer> rfPerPulse = () -> 128;
        public static final Supplier<Integer> absorberRate = () -> 16;
        public static final Supplier<Integer> ventBaseRate = () -> 4;
        public static final Supplier<Integer> ventRelativeRate = () -> 100;
        public static final Supplier<Integer> maxHeat = () -> 2000;
        public static final Supplier<Integer> maxUnstableTicks = () -> 600;
        public static final Supplier<Integer> reactorMaxEnergyOutput = () -> 25_000;
        public static final Supplier<Boolean> safeMode = () -> null;
        public static final Supplier<Integer> safeModeCooldown = () -> 2400;
    }

    public static final class WrongBoolTypeConfig {
        public static final Supplier<Integer> maxSize = () -> 66;
        public static final Supplier<Integer> rfPerPulse = () -> 128;
        public static final Supplier<Integer> absorberRate = () -> 16;
        public static final Supplier<Integer> ventBaseRate = () -> 4;
        public static final Supplier<Integer> ventRelativeRate = () -> 100;
        public static final Supplier<Integer> maxHeat = () -> 2000;
        public static final Supplier<Integer> maxUnstableTicks = () -> 600;
        public static final Supplier<Integer> reactorMaxEnergyOutput = () -> 25_000;
        public static final Supplier<String> safeMode = () -> "true";
        public static final Supplier<Integer> safeModeCooldown = () -> 2400;
    }

    // --- Synthetic recipe fixtures ---

    public record SyntheticFluid(long amount) {
        public boolean isEmpty() { return this == EMPTY_FLUID; }
    }

    private static final SyntheticFluid EMPTY_FLUID = new SyntheticFluid(0);

    public record SyntheticOritechRecipe(Object type, Object getInputs, int getTime, Object getFluidInput) {
        public Object getType() { return type; }
    }

    /** Public recipe contract mirroring net.minecraft.world.item.crafting.Recipe without MC bootstrap. */
    public interface PublicRecipeContract {
        Object getType();
    }

    /** Private class implementing a public interface (simulates non-public mod/KubeJS Recipe classes). */
    private static final class PrivateModRecipe implements PublicRecipeContract {
        private final Object type;
        PrivateModRecipe(Object type) { this.type = type; }
        @Override public Object getType() { return type; }
    }

    /** Public base class extended by a private subclass overriding getType(). */
    public static class PublicBaseRecipe {
        private final Object type;
        public PublicBaseRecipe(Object type) { this.type = type; }
        public Object getType() { return type; }
    }

    private static final class PrivateSubclassRecipe extends PublicBaseRecipe {
        PrivateSubclassRecipe(Object type) { super(type); }
        @Override public Object getType() { return super.getType(); }
    }

    /** Public class nested inside a private outer class: Modifier.isPublic is true, yet canAccess is false! */
    private static final class HiddenOuter {
        public static final class NestedPublicRecipe implements PublicRecipeContract {
            private final Object type;
            public NestedPublicRecipe(Object type) { this.type = type; }
            @Override public Object getType() { return type; }
        }
    }

    public static final class MalformedRecipeMissingTime {
        private final Object type;
        public MalformedRecipeMissingTime(Object type) { this.type = type; }
        public Object getType() { return type; }
        public List<?> getInputs() { return List.of("oritech:uranium_pellet"); }
        public Object getFluidInput() { return EMPTY_FLUID; }
    }

    public static final class MalformedRecipeStringDuration {
        private final Object type;
        public MalformedRecipeStringDuration(Object type) { this.type = type; }
        public Object getType() { return type; }
        public List<?> getInputs() { return List.of("oritech:uranium_pellet"); }
        public Object getTime() { return "4000"; }
        public Object getFluidInput() { return EMPTY_FLUID; }
    }

    // --- Tests ---

    @Test
    void maxInteriorSizeConvertsOuterMultiblockLimitWithoutUnderflow() {
        assertEquals(62, LocalConfigReader.maxInteriorSize(64)); // Oritech 1.2.13
        assertEquals(14, LocalConfigReader.maxInteriorSize(16));
        assertEquals(1, LocalConfigReader.maxInteriorSize(3));   // Minimum valid 3x3x3 outer -> 1x1x1 core
        assertEquals(0, LocalConfigReader.maxInteriorSize(2));   // Outer 2x2x2 has zero interior
        assertEquals(0, LocalConfigReader.maxInteriorSize(1));
        assertEquals(0, LocalConfigReader.maxInteriorSize(0));
        assertEquals(0, LocalConfigReader.maxInteriorSize(-5));
        assertEquals(0, LocalConfigReader.maxInteriorSize(Integer.MIN_VALUE));
        assertEquals(Integer.MAX_VALUE - 2, LocalConfigReader.maxInteriorSize(Integer.MAX_VALUE));
    }

    @Test
    void readConfigParsesDefaultCustomAndMixedHolders() throws Exception {
        LocalConfigReader.ConfigValues defaults = LocalConfigReader.readConfig(DefaultConfig.class);
        assertEquals(new LocalConfigReader.ConfigValues(62, 64, 16, 4, 100, 2000, 600, 25_000, false, 2400), defaults);

        assertEquals(com.justenoughoritechclient.accel.AcceleratorConfig.DEFAULT,
                LocalConfigReader.readAcceleratorConfig(DefaultConfig.class, false));

        LocalConfigReader.ConfigValues custom = LocalConfigReader.readConfig(CustomConfig.class);
        assertEquals(new LocalConfigReader.ConfigValues(14, 38, 16, 4, 100, 4000, 400, 75_000, true, 0), custom);

        LocalConfigReader.ConfigValues mixed = LocalConfigReader.readConfig(MixedHolderSchemaConfig.class);
        assertEquals(new LocalConfigReader.ConfigValues(32, 64, 12, 0, 50, 3000, 0, 100_000, true, 1200), mixed);

        LocalConfigReader.ConfigValues bounds = LocalConfigReader.readConfig(ExactIntBoundsLongConfig.class);
        assertEquals(Integer.MAX_VALUE - 2, bounds.maxSize());
        assertEquals(Integer.MAX_VALUE, bounds.rfPerPulse());
        assertEquals(Integer.MIN_VALUE, bounds.ventBaseRate());
    }

    @Test
    void readConfigRejectsMalformedOrUnloadedSchemasCleanly() {
        assertThrows(NoSuchFieldException.class, () -> LocalConfigReader.readConfig(MissingFieldConfig.class));
        assertThrows(IllegalStateException.class, () -> LocalConfigReader.readConfig(NullHolderConfig.class));
        IllegalArgumentException nullInt = assertThrows(IllegalArgumentException.class,
                () -> LocalConfigReader.readConfig(NullValueConfig.class));
        assertTrue(nullInt.getMessage().contains("null"), nullInt.getMessage());
        assertThrows(IllegalStateException.class, () -> LocalConfigReader.readConfig(UnloadedNeoForgeConfig.class));
        assertThrows(IllegalArgumentException.class, () -> LocalConfigReader.readConfig(OverflowLongConfig.class));
        assertThrows(IllegalArgumentException.class, () -> LocalConfigReader.readConfig(UnderflowLongConfig.class));
        IllegalArgumentException fp = assertThrows(IllegalArgumentException.class,
                () -> LocalConfigReader.readConfig(FloatingPointConfig.class));
        assertTrue(fp.getMessage().contains("java.lang.Double"), fp.getMessage());
        IllegalArgumentException nullBool = assertThrows(IllegalArgumentException.class,
                () -> LocalConfigReader.readConfig(NullBoolConfig.class));
        assertTrue(nullBool.getMessage().contains("null"), nullBool.getMessage());
        IllegalArgumentException wrongBool = assertThrows(IllegalArgumentException.class,
                () -> LocalConfigReader.readConfig(WrongBoolTypeConfig.class));
        assertTrue(wrongBool.getMessage().contains("java.lang.String"), wrongBool.getMessage());
    }

    @Test
    void validateEnforcesExactBoundariesAndIssuePriorityOrder() {
        var fuels = List.of(new ReactorConfigPayload.FuelOption("oritech:uranium_pellet", 4000));
        var coolants = List.of("minecraft:ice");

        // Minimum valid values (1 for strictly positive fields, 0 for non-negative fields)
        var minValid = new LocalConfigReader.ConfigValues(1, 1, 1, 0, 1, 1, 0, 1, false, 0);
        assertNull(LocalConfigReader.validate(minValid, fuels, coolants, true, true));

        // Each single invalid boundary must trigger config_invalid
        List<LocalConfigReader.ConfigValues> invalidConfigs = List.of(
                new LocalConfigReader.ConfigValues(0, 1, 1, 0, 1, 1, 0, 1, false, 0),
                new LocalConfigReader.ConfigValues(-1, 1, 1, 0, 1, 1, 0, 1, false, 0),
                new LocalConfigReader.ConfigValues(1, 0, 1, 0, 1, 1, 0, 1, false, 0),
                new LocalConfigReader.ConfigValues(1, 1, 0, 0, 1, 1, 0, 1, false, 0),
                new LocalConfigReader.ConfigValues(1, 1, 1, -1, 1, 1, 0, 1, false, 0),
                new LocalConfigReader.ConfigValues(1, 1, 1, 0, 0, 1, 0, 1, false, 0),
                new LocalConfigReader.ConfigValues(1, 1, 1, 0, 1, 0, 0, 1, false, 0),
                new LocalConfigReader.ConfigValues(1, 1, 1, 0, 1, 1, -1, 1, false, 0),
                new LocalConfigReader.ConfigValues(1, 1, 1, 0, 1, 1, 0, 0, false, 0),
                new LocalConfigReader.ConfigValues(1, 1, 1, 0, 1, 1, 0, 1, true, -1)
        );
        for (var invalid : invalidConfigs) {
            assertEquals("gui.just_enough_oritech_client.config_invalid",
                    LocalConfigReader.validate(invalid, fuels, coolants, true, true),
                    "Expected config_invalid for " + invalid);
        }

        // Strict issue priority: config_invalid > no_fuel > no_coolant > missing_blocks > physics_changed
        assertEquals("gui.just_enough_oritech_client.config_invalid",
                LocalConfigReader.validate(invalidConfigs.getFirst(), List.of(), List.of(), false, false));
        assertEquals("gui.just_enough_oritech_client.no_fuel",
                LocalConfigReader.validate(minValid, List.of(), List.of(), false, false));
        assertEquals("gui.just_enough_oritech_client.no_coolant",
                LocalConfigReader.validate(minValid, fuels, List.of(), false, false));
        assertEquals("gui.just_enough_oritech_client.missing_blocks",
                LocalConfigReader.validate(minValid, fuels, coolants, false, false));
        assertEquals("gui.just_enough_oritech_client.physics_unverified",
                LocalConfigReader.validate(minValid, fuels, coolants, true, false));

        // Soft UNVERIFIED: physics hash changed keeps compatible=true while marking reactorPhysicsVerified=false!
        ReactorConfigPayload unverified = LocalConfigReader.buildPayload(
                "1.2.99", minValid, fuels, coolants, true, false);
        assertTrue(unverified.compatible(), "Unverified physics hash must NOT hard-block simulation");
        assertFalse(unverified.reactorPhysicsVerified());
        assertEquals("gui.just_enough_oritech_client.physics_unverified", unverified.compatibilityIssue());

        // Missing API still hard-blocks with compatible=false!
        ReactorConfigPayload missingApi = LocalConfigReader.buildPayload(
                "3.0.0", minValid, fuels, coolants, true, PhysicsCompatibility.Status.MISSING_API,
                new LocalConfigReader.AcceleratorSnapshot(false, false, "", com.justenoughoritechclient.accel.AcceleratorConfig.DEFAULT, List.of()));
        assertFalse(missingApi.compatible());
        assertEquals("gui.just_enough_oritech_client.missing_data", missingApi.compatibilityIssue());
    }

    @Test
    void buildPayloadForwardsAllFieldsPreservesWithinLimitAndCapsOversizedLists() {
        var values = new LocalConfigReader.ConfigValues(14, 38, 16, 4, 100, 4000, 400, 75_000, true, 1200);

        // Normal small lists (<= MAX_RESOURCES) must pass through intact along with all 10 config values
        var smallFuels = List.of(
                new ReactorConfigPayload.FuelOption("oritech:small_uranium_pellet", 400),
                new ReactorConfigPayload.FuelOption("oritech:uranium_pellet", 4000));
        var smallCoolants = List.of("minecraft:blue_ice", "minecraft:ice", "minecraft:packed_ice");
        ReactorConfigPayload normal = LocalConfigReader.buildPayload(
                "1.2.13", values, smallFuels, smallCoolants, true, true);
        assertTrue(normal.compatible());
        assertEquals("1.2.13", normal.oritechVersion());
        assertEquals(14, normal.maxSize());
        assertEquals(38, normal.rfPerPulse());
        assertEquals(16, normal.absorberRate());
        assertEquals(4, normal.ventBaseRate());
        assertEquals(100, normal.ventRelativeRate());
        assertEquals(4000, normal.maxHeat());
        assertEquals(400, normal.maxUnstableTicks());
        assertEquals(75_000, normal.outputPerPort());
        assertTrue(normal.safeMode());
        assertEquals(1200, normal.safeModeCooldown());
        assertEquals(smallFuels, normal.fuels());
        assertEquals(smallCoolants, normal.coolants());
        assertEquals("", normal.compatibilityIssue());

        // Exact MAX_RESOURCES boundary is preserved without truncation
        var exactFuels = new ArrayList<ReactorConfigPayload.FuelOption>(ReactorConfigPayload.MAX_RESOURCES);
        var exactCoolants = new ArrayList<String>(ReactorConfigPayload.MAX_RESOURCES);
        for (int i = 0; i < ReactorConfigPayload.MAX_RESOURCES; i++) {
            exactFuels.add(new ReactorConfigPayload.FuelOption("mod:fuel_" + i, 100 + i));
            exactCoolants.add("mod:coolant_" + i);
        }
        ReactorConfigPayload exact = LocalConfigReader.buildPayload(
                "1.2.13", values, exactFuels, exactCoolants, true, true);
        assertEquals(ReactorConfigPayload.MAX_RESOURCES, exact.fuels().size());
        assertEquals(ReactorConfigPayload.MAX_RESOURCES, exact.coolants().size());

        // Oversized lists (> MAX_RESOURCES) are capped cleanly and long version strings clamped to 64 chars
        var manyFuels = new ArrayList<>(exactFuels);
        var manyCoolants = new ArrayList<>(exactCoolants);
        for (int i = ReactorConfigPayload.MAX_RESOURCES; i < 4500; i++) {
            manyFuels.add(new ReactorConfigPayload.FuelOption("mod:fuel_" + i, 100 + i));
            manyCoolants.add("mod:coolant_" + i);
        }
        String longVersion = "1.2.13+git." + "a".repeat(80);
        ReactorConfigPayload capped = LocalConfigReader.buildPayload(
                longVersion, values, manyFuels, manyCoolants, true, true);
        assertTrue(capped.compatible());
        assertEquals(ReactorConfigPayload.MAX_VERSION_LENGTH, capped.oritechVersion().length());
        assertTrue(longVersion.startsWith(capped.oritechVersion()));
        assertEquals(ReactorConfigPayload.MAX_RESOURCES, capped.fuels().size());
        assertEquals(ReactorConfigPayload.MAX_RESOURCES, capped.coolants().size());

        assertEquals("unknown", LocalConfigReader.clampVersion(null));
        assertEquals("unknown", LocalConfigReader.clampVersion("   "));
        assertEquals("1.2.13", LocalConfigReader.clampVersion("1.2.13"));
        String exactMaxVersion = "v".repeat(ReactorConfigPayload.MAX_VERSION_LENGTH);
        assertEquals(exactMaxVersion, LocalConfigReader.clampVersion(exactMaxVersion));
    }

    @Test
    void copiedEmptyFluidIngredientKeepsFuelAndCollisionRecipes() throws ReflectiveOperationException {
        var copy = new SyntheticFluid(EMPTY_FLUID.amount());
        assertFalse(copy.isEmpty());
        var fuel = new SyntheticOritechRecipe("reactor", List.of("oritech:uranium_pellet"), 4000, copy);
        assertEquals(List.of(new ReactorConfigPayload.FuelOption("oritech:uranium_pellet", 4000)),
                LocalConfigReader.extractFuels(List.of(fuel), "reactor", item -> List.of(item.toString())));

        var collision = new SyntheticCollisionRecipe("collision", List.of("a:first", "b:second"),
                List.of("minecraft:diamond"), 500, copy);
        var recipes = LocalConfigReader.extractCollisionRecipes(
                List.of(java.util.Map.entry("mod:diamond", collision)), "collision",
                item -> List.of(item.toString()), result -> new LocalConfigReader.OutputSpec(result.toString(), 1));
        assertEquals(1, recipes.size());
        assertEquals("minecraft:diamond", recipes.getFirst().outputId());
    }

    @Test
    void extractFuelsHandlesOritechRecipesNonPublicRecipesAndFiltersInvalidEntriesDeterministically() throws Exception {
        Object reactorType = new Object();
        Object pulverizerType = new Object();
        Object otherModType = new Object();
        PublicRecipeContract anonymousRecipe = new PublicRecipeContract() {
            @Override public Object getType() { return otherModType; }
        };

        List<Object> recipes = List.of(
                // Private, subclass, hidden-outer nested public, and anonymous Recipe implementations must NOT throw!
                new PrivateModRecipe(otherModType),
                new PrivateSubclassRecipe(otherModType),
                new HiddenOuter.NestedPublicRecipe(otherModType),
                anonymousRecipe,
                // Valid Oritech 1.2.13 recipes in intentionally unsorted order (including duration == 1 boundary)
                new SyntheticOritechRecipe(reactorType, List.of("oritech:uranium_pellet"), 4000, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, List.of("oritech:small_uranium_pellet"), 400, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, List.of("oritech:plutonium_pellet"), 40_000, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, List.of("oritech:small_plutonium_pellet"), 4000, null),
                new SyntheticOritechRecipe(reactorType, List.of("mod:min_duration"), 1, EMPTY_FLUID),
                // Multi-item tag ingredient (expands to 2 valid items + ignored null/air/blank)
                new SyntheticOritechRecipe(reactorType, List.of("#tag:custom_fuels"), 1200, EMPTY_FLUID),
                // Duplicate uranium_pellet later in list must keep first duration (4000, not 9999)
                new SyntheticOritechRecipe(reactorType, List.of("oritech:uranium_pellet"), 9999, EMPTY_FLUID),
                // Filtered cases:
                new SyntheticOritechRecipe(pulverizerType, List.of("oritech:copper_ore"), 200, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, null, 4000, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, "not_a_list", 4000, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, List.of(), 4000, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, List.of("a:one", "a:two"), 4000, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, List.of("a:zero_time"), 0, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, List.of("a:neg_time"), -100, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, List.of("a:requires_water"), 4000, new SyntheticFluid(1000)),
                new SyntheticOritechRecipe(reactorType, List.of("a:one_unit_of_fluid"), 4000, new SyntheticFluid(1))
        );

        var fuels = LocalConfigReader.extractFuels(recipes, reactorType, raw -> {
            if ("#tag:custom_fuels".equals(raw)) {
                return Arrays.asList("mod:fuel_b", null, "minecraft:air", "", "   ", "mod:fuel_a");
            }
            return List.of(raw.toString());
        });

        assertEquals(List.of(
                new ReactorConfigPayload.FuelOption("mod:fuel_a", 1200),
                new ReactorConfigPayload.FuelOption("mod:fuel_b", 1200),
                new ReactorConfigPayload.FuelOption("mod:min_duration", 1),
                new ReactorConfigPayload.FuelOption("oritech:plutonium_pellet", 40_000),
                new ReactorConfigPayload.FuelOption("oritech:small_plutonium_pellet", 4000),
                new ReactorConfigPayload.FuelOption("oritech:small_uranium_pellet", 400),
                new ReactorConfigPayload.FuelOption("oritech:uranium_pellet", 4000)
        ), fuels);
    }

    @Test
    void extractFuelsThrowsOnBrokenFutureRecipeSchema() {
        Object reactorType = new Object();
        assertThrows(NoSuchMethodException.class, () -> LocalConfigReader.extractFuels(
                List.of(new MalformedRecipeMissingTime(reactorType)), reactorType, r -> List.of(r.toString())));
        assertThrows(IllegalArgumentException.class, () -> LocalConfigReader.extractFuels(
                List.of(new MalformedRecipeStringDuration(reactorType)), reactorType, r -> List.of(r.toString())));
    }

    @Test
    void readWithNullServerReturnsMissingDataPayloadInsteadOfThrowing() {
        ReactorConfigPayload payload = LocalConfigReader.read(null);
        assertFalse(payload.compatible());
        assertEquals("unknown", payload.oritechVersion());
        assertEquals("gui.just_enough_oritech_client.missing_data", payload.compatibilityIssue());
        assertTrue(payload.fuels().isEmpty());
        assertTrue(payload.coolants().isEmpty());
    }

    public static final class ValidTagContent {
        public static final TagKey<Item> REACTOR_COOLANT =
                TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("oritech", "reactor_coolant_items"));
    }

    public static final class WrongTypeTagContent {
        public static final String REACTOR_COOLANT = "not_a_tag_key";
    }

    public static final class MissingFieldTagContent {}

    public static final class ValidRecipeContent {
        public static final RecipeType<Recipe<?>> REACTOR = new RecipeType<>() {};
        public static final RecipeType<Recipe<?>> PARTICLE_COLLISION = new RecipeType<>() {};
    }

    public static final class NonRecipeTypeRecipeContent {
        public static final String REACTOR = "not_a_recipe_type";
    }

    public static final class MissingFieldRecipeContent {}

    @Test
    void realJarHasBlockStatesForBothMachines() throws IOException {
        try (var zip = new ZipFile(OritechTestJar.require().toFile())) {
            Predicate<ResourceLocation> hasState = id ->
                    zip.getEntry("assets/" + id.getNamespace() + "/blockstates/" + id.getPath() + ".json") != null;
            assertTrue(LocalConfigReader.hasRequiredBlocks(hasState));
            assertTrue(LocalConfigReader.hasRequiredAcceleratorBlocks(hasState));
        }
    }

    @Test
    void hasRequiredBlocksChecksEveryRequiredOritechBlockAndNamespace() {
        assertEquals(10, LocalConfigReader.REQUIRED_BLOCKS.size());
        Set<ResourceLocation> all = new HashSet<>();
        for (String id : LocalConfigReader.REQUIRED_BLOCKS) {
            all.add(ResourceLocation.fromNamespaceAndPath("oritech", id));
        }
        assertTrue(LocalConfigReader.hasRequiredBlocks(all::contains));

        // Removing any single required block must return false
        for (String id : LocalConfigReader.REQUIRED_BLOCKS) {
            Set<ResourceLocation> missingOne = new HashSet<>(all);
            missingOne.remove(ResourceLocation.fromNamespaceAndPath("oritech", id));
            assertFalse(LocalConfigReader.hasRequiredBlocks(missingOne::contains),
                    "Expected false when missing oritech:" + id);

            // Wrong namespace must not satisfy the check
            missingOne.add(ResourceLocation.fromNamespaceAndPath("minecraft", id));
            assertFalse(LocalConfigReader.hasRequiredBlocks(missingOne::contains),
                    "Wrong namespace minecraft:" + id + " must not satisfy oritech:" + id);
        }
    }

    @Test
    void discoverCoolantsReturnsSortedItemsAndHandlesInvalidTagContentSchemas() throws Exception {
        List<String> items = Arrays.asList(
                "minecraft:packed_ice", null, "minecraft:air", "minecraft:stone",
                "minecraft:ice", "minecraft:blue_ice", "mod:blank_key", "mod:null_key"
        );
        // Include minecraft:air and mod:null_key in tagged set to prove AIR and null/blank keys are filtered out!
        Set<String> tagged = Set.of(
                "minecraft:air", "minecraft:packed_ice", "minecraft:ice",
                "minecraft:blue_ice", "mod:blank_key", "mod:null_key");

        List<String> discovered = LocalConfigReader.discoverCoolants(
                ValidTagContent.class,
                items,
                "minecraft:air"::equals,
                (item, tag) -> tag.equals(ValidTagContent.REACTOR_COOLANT) && tagged.contains(item),
                item -> "mod:null_key".equals(item) ? null : "mod:blank_key".equals(item) ? "   " : item
        );
        assertEquals(List.of("minecraft:blue_ice", "minecraft:ice", "minecraft:packed_ice"), discovered);

        assertEquals(List.of(), LocalConfigReader.discoverCoolants(
                WrongTypeTagContent.class, items, x -> false, (a, b) -> true, x -> x));
        assertThrows(NoSuchFieldException.class, () -> LocalConfigReader.discoverCoolants(
                MissingFieldTagContent.class, items, x -> false, (a, b) -> true, x -> x));
    }

    @Test
    void readRecipeTypesUsesDirectOritechFields() throws Exception {
        Optional<RecipeType<?>> type = LocalConfigReader.readReactorRecipeType(ValidRecipeContent.class);
        assertTrue(type.isPresent());
        assertSame(ValidRecipeContent.REACTOR, type.get());
        assertSame(ValidRecipeContent.PARTICLE_COLLISION,
                LocalConfigReader.readCollisionRecipeType(ValidRecipeContent.class).orElseThrow());

        assertTrue(LocalConfigReader.readReactorRecipeType(NonRecipeTypeRecipeContent.class).isEmpty());
        assertThrows(NoSuchFieldException.class,
                () -> LocalConfigReader.readReactorRecipeType(MissingFieldRecipeContent.class));
    }

    @Test
    void extractFuelsHandlesNullRecipesAndNullIngredientMappingsSafely() throws Exception {
        Object reactorType = new Object();
        List<Object> recipes = Arrays.asList(
                null,
                new SyntheticOritechRecipe(reactorType, List.of("null_ids"), 4000, EMPTY_FLUID),
                new SyntheticOritechRecipe(reactorType, List.of("oritech:uranium_pellet"), 4000, EMPTY_FLUID)
        );
        var fuels = LocalConfigReader.extractFuels(recipes, reactorType,
                raw -> "null_ids".equals(raw) ? null : List.of(raw.toString()));
        assertEquals(List.of(new ReactorConfigPayload.FuelOption("oritech:uranium_pellet", 4000)), fuels);
    }

    public record SyntheticCollisionRecipe(
            Object type, Object getInputs, Object getResults, int getTime, Object getFluidInput
    ) {
        public Object getType() { return type; }
    }

    @Test
    void extractCollisionRecipesHandlesCustomRecipesFiltersInvalidAndIsolatesBrokenIngredients() throws Exception {
        Object collisionType = new Object();
        Object otherType = new Object();

        var entries = List.<java.util.Map.Entry<String, Object>>of(
                java.util.Map.entry("bhc:blue_heart_oritech", new SyntheticCollisionRecipe(
                        collisionType, List.of("bhc:yellow_heart_melted", "bhc:green_heart_melted"),
                        List.of("bhc:blue_heart:1"), 10_000, EMPTY_FLUID)),
                java.util.Map.entry("kubejs:hyper_core", new SyntheticCollisionRecipe(
                        collisionType, List.of("#c:ingots/steel", "oritech:fluxite"),
                        List.of("kubejs:hyper_core:4"), 25_000, EMPTY_FLUID)),
                // Filtered: 3 inputs (impossible in 2-beam collider)
                java.util.Map.entry("mod:three_inputs", new SyntheticCollisionRecipe(
                        collisionType, List.of("a:1", "a:2", "a:3"),
                        List.of("mod:out:1"), 500, EMPTY_FLUID)),
                // Filtered: non-empty getFluidInput (tryCraftResult always passes FluidStack.EMPTY)
                java.util.Map.entry("mod:requires_fluid", new SyntheticCollisionRecipe(
                        collisionType, List.of("a:1", "a:2"),
                        List.of("mod:out:1"), 500, new SyntheticFluid(1000))),
                // Filtered: throwing broken custom ingredient must NOT abort remaining valid recipes!
                java.util.Map.entry("mod:broken_tag", new SyntheticCollisionRecipe(
                        collisionType, List.of("THROW_ME", "a:2"),
                        List.of("mod:out:1"), 500, EMPTY_FLUID)),
                java.util.Map.entry("mod:other_machine", new SyntheticCollisionRecipe(
                        otherType, List.of("a:1", "a:2"),
                        List.of("mod:out:1"), 500, EMPTY_FLUID))
        );

        var recipes = LocalConfigReader.extractCollisionRecipes(
                entries,
                collisionType,
                raw -> {
                    if ("THROW_ME".equals(raw)) throw new IllegalStateException("Unbound custom tag");
                    if ("#c:ingots/steel".equals(raw)) return List.of("oritech:steel_ingot", "custommaterials:steel_ingot");
                    return List.of(raw.toString());
                },
                raw -> {
                    String[] parts = raw.toString().split(":");
                    return new LocalConfigReader.OutputSpec(parts[0] + ":" + parts[1], Integer.parseInt(parts[2]));
                }
        );

        assertEquals(2, recipes.size());
        assertEquals("bhc:blue_heart_oritech", recipes.get(0).recipeId());
        assertEquals(10_000, recipes.get(0).energyJoules());
        assertEquals("kubejs:hyper_core", recipes.get(1).recipeId());
        assertEquals(4, recipes.get(1).outputCount());
        assertEquals(25_000, recipes.get(1).energyJoules());
        assertEquals(2, recipes.get(1).inputAIds().size());
    }

    @Test
    void acceleratorConfigAcceptsZeroBoundsAndHandlesDisabledSpecialGoalsWithoutOverflow() {
        var zeroCfg = new com.justenoughoritechclient.accel.AcceleratorConfig(
                10, 2.5, 0, 0L, 0, 0, 0, 0, 0.0, 0, true);
        assertTrue(zeroCfg.isValid(), "Valid Oritech 0-range config values must not fail isValid()");
        assertEquals(2, zeroCfg.requiredEndPortalEnergy());
        assertEquals(2, zeroCfg.requiredNetherPortalEnergy());
        assertEquals(1, zeroCfg.requiredBlackHoleSpeed());

        var disabledCfg = new com.justenoughoritechclient.accel.AcceleratorConfig(
                10, 2.5, 10, 5_000_000L, 5_000, Integer.MAX_VALUE, Integer.MAX_VALUE, 1_000_000, 1.0, 50_000, true);
        assertTrue(disabledCfg.isValid());
        assertEquals(Integer.MAX_VALUE, disabledCfg.requiredEndPortalEnergy(), "Must not overflow int on Integer.MAX_VALUE");
        assertEquals(Integer.MAX_VALUE, disabledCfg.requiredBlackHoleSpeed(), "Must not overflow int on Integer.MAX_VALUE");
        assertTrue(disabledCfg.isSpecialGoalEnabled(com.justenoughoritechclient.accel.AcceleratorDesigner.GoalMode.NETHER_PORTAL));
        assertFalse(disabledCfg.isSpecialGoalEnabled(com.justenoughoritechclient.accel.AcceleratorDesigner.GoalMode.END_PORTAL));
        assertFalse(disabledCfg.isSpecialGoalEnabled(com.justenoughoritechclient.accel.AcceleratorDesigner.GoalMode.BLACK_HOLE));
        assertTrue(disabledCfg.isSpecialGoalEnabled(com.justenoughoritechclient.accel.AcceleratorDesigner.GoalMode.CUSTOM_SPEED));
    }

    @Test
    void snapshotPreservesIndependentMachineCompatibility() throws ReflectiveOperationException {
        var config = LocalConfigReader.readConfig(DefaultConfig.class);
        var accel = LocalConfigReader.readAcceleratorConfig(DefaultConfig.class, false);
        var recipes = List.of(new ReactorConfigPayload.CollisionRecipe("oritech:particle/heavy_core",
                List.of("minecraft:reinforced_deepslate"), List.of("oritech:duratium_dust"),
                "minecraft:heavy_core", 1, 8000));
        var fuels = List.of(new ReactorConfigPayload.FuelOption("oritech:uranium_pellet", 4000));
        var coolants = List.of("minecraft:ice");
        var verified = PhysicsCompatibility.Status.VERIFIED;
        var snapshot = LocalConfigReader.buildPayload("1.2.13", config, fuels, coolants, true, verified,
                LocalConfigReader.buildAcceleratorSnapshot(accel, recipes, true, verified));
        assertTrue(snapshot.compatible() && snapshot.reactorPhysicsVerified());
        assertTrue(snapshot.acceleratorCompatible() && snapshot.acceleratorPhysicsVerified());
        assertEquals(recipes, snapshot.collisionRecipes());
        assertFalse(snapshot.acceleratorConfig().bendTripleMin());

        var partial = LocalConfigReader.buildPayload("1.2.13", config, fuels, coolants, true,
                PhysicsCompatibility.Status.MISSING_API,
                LocalConfigReader.buildAcceleratorSnapshot(accel, recipes, true, PhysicsCompatibility.Status.UNVERIFIED_HASH));
        assertFalse(partial.compatible());
        assertTrue(partial.acceleratorCompatible());
        assertFalse(partial.acceleratorPhysicsVerified());
        assertEquals("gui.just_enough_oritech_client.physics_unverified", partial.acceleratorIssue());
        assertEquals(recipes, partial.collisionRecipes());
    }

    @Test
    void buildPayloadWithNullListsMarksNoFuelAndEmptyLists() {
        var values = new LocalConfigReader.ConfigValues(64, 128, 16, 4, 100, 2000, 600, 25_000, false, 2400);
        ReactorConfigPayload payload = LocalConfigReader.buildPayload("1.2.13", values, null, null, true, true);
        assertFalse(payload.compatible());
        assertEquals("gui.just_enough_oritech_client.no_fuel", payload.compatibilityIssue());
        assertTrue(payload.fuels().isEmpty());
        assertTrue(payload.coolants().isEmpty());
    }
}
