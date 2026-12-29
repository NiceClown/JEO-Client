package com.justenoughoritechclient.network;

import com.justenoughoritechclient.JustEnoughOritech;
import com.justenoughoritechclient.steam.SteamPlant;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.function.Supplier;

/** Separate from reactor compatibility. A missing steam recipe must never disable the other planners. */
public record SteamSnapshot(SteamPlant.Settings settings, SteamPlant.Supply supply) {
    public SteamSnapshot(SteamPlant.Settings settings) { this(settings, SteamPlant.Supply.NONE); }
    public static final String GENERATOR = "oritech:bio_generator";
    public static final String PIPE = "oritech:fluid_pipe";
    public static final String CONNECTION = "oritech:fluid_pipe_connection";
    public static final String ENGINE = "oritech:steam_engine";
    public static final String BOILER = "oritech:steam_boiler_addon";
    public static final String VERIFIED = "2.0.0-exp17";
    private static final boolean LEGACY = false;
    private static Object configValue(Object instance, String name) throws ReflectiveOperationException {
        Object value = instance.getClass().getField(name).get(instance);
        return value instanceof Supplier<?> supplier ? supplier.get() : value;
    }

    private static Number number(Object instance, String name) throws ReflectiveOperationException {
        return (Number)configValue(instance,name);
    }

    private static int amount(Object recipe, Fluid steam) throws ReflectiveOperationException {
        var input = (java.util.Optional<?>)recipe.getClass().getMethod("fluidInput").invoke(recipe);
        if (!(input.orElse(null) instanceof net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient fluid)) return 0;
        return fluid.test(new net.neoforged.neoforge.fluids.FluidStack(steam,fluid.amount())) ? fluid.amount() : 0;
    }

    private static SteamPlant.Supply supply(java.util.Collection<net.minecraft.world.item.crafting.RecipeHolder<?>> recipes, Object generators, Class<?> content) {
        try {
            for (String id : java.util.List.of(GENERATOR, BOILER, PIPE, CONNECTION, "oritech:machine_core_1")) {
                if (!BuiltInRegistries.BLOCK.containsKey(Identifier.parse(id))) return SteamPlant.Supply.NONE;
            }
            var bio = content.getField("BIO_GENERATOR").get(null);
            var recipeType = bio instanceof Supplier<?> supplier ? supplier.get() : bio;
            if (recipes.stream().noneMatch(h -> h.value().getType() == recipeType))
                return SteamPlant.Supply.NONE;
            var pipe = Class.forName("rearth.oritech.block.entity.pipes.FluidPipeInterfaceEntity");
            var period = pipe.getDeclaredField("TRANSFER_PERIOD");
            period.setAccessible(true);
            return new SteamPlant.Supply(number(configValue(generators,"bioGeneratorData"),"energyPerTick").intValue(),
                    pipe.getField("MAX_TRANSFER_RATE").getInt(null),period.getInt(null));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            JustEnoughOritech.LOGGER.warn("Steam boiler bank unavailable",e);
            return SteamPlant.Supply.NONE;
        }
    }

    public static SteamSnapshot capture(java.util.Collection<net.minecraft.world.item.crafting.RecipeHolder<?>> recipes) {
        try {
            var config = Class.forName("rearth.oritech.config.OritechConfig");
            Object generators = config.getField("generators").get(null);
            Object data = configValue(generators,"steamEngineData");
            var engine = Class.forName("rearth.oritech.block.entity.generators.SteamEngineEntity");
            var chain = engine.getDeclaredField("MAX_CHAIN_SIZE");
            var speed = engine.getDeclaredField("MAX_SPEED");
            chain.setAccessible(true);
            speed.setAccessible(true);
            if (2*chain.getInt(null)+1 != SteamPlant.MAX_ENGINES || speed.getInt(null) != (LEGACY ? 10 : 25))
                throw new IllegalStateException("Unknown engine limits");
            var content = Class.forName("rearth.oritech.init.recipes.RecipeContent");
            Object type = content.getField("STEAM_ENGINE").get(null);
            if (type instanceof Supplier<?> supplier) type = supplier.get();
            var steam = BuiltInRegistries.FLUID.getValue(Identifier.parse((String)configValue(generators,"steamId")));
            if (steam == null || steam == Fluids.EMPTY) throw new IllegalStateException("Unknown steam fluid");
            int rate = 0;
            for (var holder : recipes) {
                if (holder.value().getType() != type) continue;
                int next = amount(holder.value(),steam);
                if (next <= 0) continue;
                if (rate != 0 && next != rate) throw new IllegalStateException("Ambiguous steam recipes");
                rate = next;
            }
            var s = new SteamPlant.Settings(LEGACY,rate,
                    (int)(number(data,"steamBoilerCapacityBuckets").doubleValue()*1000),
                    engine.getField("STEAM_AMOUNT_MULTIPLIER").getFloat(null),
                    number(data,"steamToRfRatio").intValue(),number(data,"maxEnergyExtraction").longValue(),
                    number(data,"energyCapacity").longValue(),number(data,"rfToSteamRatio").doubleValue());
            if (!s.usable()) throw new IllegalStateException("Invalid settings or missing steam recipe");
            return new SteamSnapshot(s,supply(recipes,generators,content));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            JustEnoughOritech.LOGGER.warn("Steam planner unavailable",e);
            return new SteamSnapshot(null);
        }
    }
}
