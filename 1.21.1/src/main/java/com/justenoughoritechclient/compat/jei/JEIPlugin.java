package com.justenoughoritechclient.compat.jei;

import com.justenoughoritechclient.accel.AcceleratorDesigner;
import com.justenoughoritechclient.accel.AcceleratorParts;
import com.justenoughoritechclient.client.AcceleratorSimulatorWidget;
import com.justenoughoritechclient.client.AcceleratorTargetPickerScreen;
import com.justenoughoritechclient.client.AcceleratorWorkbench;
import com.justenoughoritechclient.client.SimulatorWidget;
import com.justenoughoritechclient.client.SteamWidget;
import com.justenoughoritechclient.network.SteamSnapshot;
import com.justenoughoritechclient.client.SimulatorPanel;
import mezz.jei.api.gui.widgets.IRecipeWidget;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenPosition;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

@JeiPlugin
public final class JEIPlugin implements IModPlugin {
    public static final RecipeType<SimulatorRecipe> TYPE = RecipeType.create(
            "just_enough_oritech_client", "reactor_simulator", SimulatorRecipe.class);

    public static final RecipeType<SteamRecipe> STEAM_TYPE = RecipeType.create(
            "just_enough_oritech_client", "steam_simulator", SteamRecipe.class);

    public static final RecipeType<AcceleratorRecipe> ACCELERATOR_TYPE = RecipeType.create(
            "just_enough_oritech_client", "accelerator_simulator", AcceleratorRecipe.class);

    private static final List<String> ACCELERATOR_CATALYST_IDS = List.of(
            AcceleratorParts.CONTROLLER_BLOCK,
            AcceleratorParts.RING_BLOCK,
            AcceleratorParts.MOTOR_BLOCK,
            AcceleratorParts.SENSOR_BLOCK,
            AcceleratorParts.COLLECTOR_BLOCK
    );

    private static mezz.jei.api.runtime.IJeiRuntime runtime;

    @Override public void onRuntimeAvailable(mezz.jei.api.runtime.IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
    }

    @Override public void onRuntimeUnavailable() {
        runtime = null;
    }

    public static boolean isReady() { return runtime != null; }

    public static void openSimulator() {
        if (runtime != null) runtime.getRecipesGui().showTypes(List.of(TYPE));
    }

    public static void openSteamStation() {
        if (runtime != null) runtime.getRecipesGui().showTypes(List.of(STEAM_TYPE));
    }

    public static void openAcceleratorSimulator() {
        if (runtime != null) runtime.getRecipesGui().showTypes(List.of(ACCELERATOR_TYPE));
    }

    public static void showRecipe(ItemStack stack) {
        if (runtime == null || stack == null || stack.isEmpty()) return;
        var focus = runtime.getJeiHelpers().getFocusFactory()
                .createFocus(RecipeIngredientRole.OUTPUT, mezz.jei.api.constants.VanillaTypes.ITEM_STACK, stack);
        runtime.getRecipesGui().show(focus);
    }

    @Override public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("just_enough_oritech_client", "jei_plugin");
    }

    @Override public void registerCategories(IRecipeCategoryRegistration registration) {
        IGuiHelper helper = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(
                new SimulatorCategory(helper),
                new SteamCategory(helper),
                new AcceleratorCategory(helper)
        );
    }

    @Override public void registerRecipes(IRecipeRegistration registration) {
        registration.addRecipes(STEAM_TYPE, List.of(new SteamRecipe()));
        registration.addRecipes(TYPE, List.of(new SimulatorRecipe()));
        registration.addRecipes(ACCELERATOR_TYPE, List.of(new AcceleratorRecipe()));
    }

    @Override public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        Block controller = lookupOritechBlock("oritech:reactor_controller");
        if (controller != null) {
            registration.addRecipeCatalysts(TYPE, controller);
        }
        for (String id : List.of(SteamSnapshot.ENGINE, SteamSnapshot.BOILER)) {
            Block part = lookupOritechBlock(id);
            if (part != null) registration.addRecipeCatalysts(STEAM_TYPE, part);
        }
        for (String id : ACCELERATOR_CATALYST_IDS) {
            Block b = lookupOritechBlock(id);
            if (b != null) {
                registration.addRecipeCatalysts(ACCELERATOR_TYPE, b);
            }
        }
    }

    private static Block lookupOritechBlock(String fullId) {
        ResourceLocation id = ResourceLocation.tryParse(fullId);
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return null;
        Block b = BuiltInRegistries.BLOCK.get(id);
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(b);
        return key != null && "oritech".equals(key.getNamespace()) ? b : null;
    }

    private record PanelWidget(SimulatorPanel panel) implements IRecipeWidget {
        @Override public ScreenPosition getPosition() { return panel.getPosition(); }
        @Override public void drawWidget(GuiGraphics graphics, double mx, double my) {
            panel.drawWidget(graphics, mx, my);
        }
        @Override public void getTooltip(ITooltipBuilder tip, double mx, double my) {
            panel.getTooltip(tip::add, mx, my);
        }
        @Override public void tick() { panel.tick(); }
    }

    public record SteamRecipe() {}
    public record SimulatorRecipe() {}
    public record AcceleratorRecipe() {}

    private static final class SteamCategory implements IRecipeCategory<SteamRecipe> {
        private final mezz.jei.api.gui.drawable.IDrawable icon;
        private final Block controller;

        SteamCategory(IGuiHelper helper) {
            Block found = lookupOritechBlock(SteamSnapshot.ENGINE);
            this.controller = found != null ? found : Blocks.FURNACE;
            this.icon = helper.createDrawableItemLike(this.controller);
        }

        @Override public RecipeType<SteamRecipe> getRecipeType() { return STEAM_TYPE; }
        @Override public Component getTitle() { return Component.translatable("jei.just_enough_oritech_client.steam.category"); }
        @Override public int getWidth() { return SteamWidget.displayWidth(); }
        @Override public int getHeight() { return SteamWidget.displayHeight(); }
        @Override public mezz.jei.api.gui.drawable.IDrawable getIcon() { return icon; }

        @Override public void setRecipe(mezz.jei.api.gui.builder.IRecipeLayoutBuilder builder,
                                        SteamRecipe recipe, IFocusGroup focuses) {
            builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).addItemLike(controller);
            var boiler = lookupOritechBlock(SteamSnapshot.BOILER);
            if (boiler != null) builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).addItemLike(boiler);
            builder.addInvisibleIngredients(RecipeIngredientRole.OUTPUT).addItemLike(controller);
        }

        @Override public void createRecipeExtras(mezz.jei.api.gui.widgets.IRecipeExtrasBuilder builder,
                                                 SteamRecipe recipe, IFocusGroup focuses) {
            builder.addWidget(new PanelWidget(new SteamWidget()));
        }
    }

    private static final class SimulatorCategory implements IRecipeCategory<SimulatorRecipe> {
        private final mezz.jei.api.gui.drawable.IDrawable icon;
        private final Block controller;

        SimulatorCategory(IGuiHelper helper) {
            Block found = lookupOritechBlock("oritech:reactor_controller");
            this.controller = found != null ? found : Blocks.FURNACE;
            this.icon = helper.createDrawableItemLike(this.controller);
        }

        @Override public RecipeType<SimulatorRecipe> getRecipeType() { return TYPE; }
        @Override public Component getTitle() { return Component.translatable("jei.just_enough_oritech_client.reactor.category"); }
        @Override public int getWidth() { return SimulatorWidget.displayWidth(); }
        @Override public int getHeight() { return SimulatorWidget.displayHeight(); }
        @Override public mezz.jei.api.gui.drawable.IDrawable getIcon() { return icon; }

        @Override public void setRecipe(mezz.jei.api.gui.builder.IRecipeLayoutBuilder builder,
                                        SimulatorRecipe recipe, IFocusGroup focuses) {
            builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).addItemLike(controller);
            builder.addInvisibleIngredients(RecipeIngredientRole.OUTPUT).addItemLike(controller);
        }

        @Override public void createRecipeExtras(mezz.jei.api.gui.widgets.IRecipeExtrasBuilder builder,
                                                 SimulatorRecipe recipe, IFocusGroup focuses) {
            builder.addWidget(new PanelWidget(new SimulatorWidget()));
        }
    }

    private static final class AcceleratorCategory implements IRecipeCategory<AcceleratorRecipe> {
        private final mezz.jei.api.gui.drawable.IDrawable icon;
        private final Block controller;

        AcceleratorCategory(IGuiHelper helper) {
            Block found = lookupOritechBlock(AcceleratorParts.CONTROLLER_BLOCK);
            this.controller = found != null ? found : Blocks.DISPENSER;
            this.icon = helper.createDrawableItemLike(this.controller);
        }

        @Override public RecipeType<AcceleratorRecipe> getRecipeType() { return ACCELERATOR_TYPE; }
        @Override public Component getTitle() { return Component.translatable("jei.just_enough_oritech_client.accelerator.category"); }
        @Override public int getWidth() { return AcceleratorSimulatorWidget.displayWidth(); }
        @Override public int getHeight() { return AcceleratorSimulatorWidget.displayHeight(); }
        @Override public mezz.jei.api.gui.drawable.IDrawable getIcon() { return icon; }

        @Override public void setRecipe(mezz.jei.api.gui.builder.IRecipeLayoutBuilder builder,
                                        AcceleratorRecipe recipe, IFocusGroup focuses) {
            var inputs = builder.addInvisibleIngredients(RecipeIngredientRole.INPUT);
            var outputs = builder.addInvisibleIngredients(RecipeIngredientRole.OUTPUT);
            inputs.addItemLike(controller);
            outputs.addItemLike(controller);
            for (String id : ACCELERATOR_CATALYST_IDS) {
                Block b = lookupOritechBlock(id);
                if (b != null && b != controller) {
                    inputs.addItemLike(b);
                    outputs.addItemLike(b);
                }
            }
        }

        @Override public void createRecipeExtras(mezz.jei.api.gui.widgets.IRecipeExtrasBuilder builder,
                                                 AcceleratorRecipe recipe, IFocusGroup focuses) {
            if (AcceleratorSimulatorWidget.uiMode() == AcceleratorSimulatorWidget.UiMode.SIMPLE
                    && focuses != null && !focuses.isEmpty()) {
                var wb = AcceleratorWorkbench.INSTANCE;
                var recipes = wb.recipes();
                if (!recipes.isEmpty()) {
                    var focusedOutput = focuses.getItemStackFocuses(RecipeIngredientRole.OUTPUT)
                            .map(f -> f.getTypedValue().getIngredient())
                            .filter(s -> s != null && !s.isEmpty())
                            .findFirst();
                    if (focusedOutput.isPresent()) {
                        ResourceLocation key = BuiltInRegistries.ITEM.getKey(focusedOutput.get().getItem());
                        if (key != null) {
                            String targetId = key.toString();
                            for (int i = 0; i < recipes.size(); i++) {
                                var r = recipes.get(i);
                                if (targetId.equals(r.outputId())) {
                                    if (wb.goalMode != AcceleratorDesigner.GoalMode.COLLISION_RECIPE
                                            || wb.selectedRecipeIndex != i) {
                                        wb.applySimpleTargetChoice(
                                                new AcceleratorTargetPickerScreen.TargetChoice.RecipeChoice(i, r));
                                    }
                                    break;
                                }
                            }
                        }
                    }
                }
            }
            builder.addWidget(new PanelWidget(new AcceleratorSimulatorWidget()));
        }
    }
}
