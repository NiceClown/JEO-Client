package com.justenoughoritechclient.client;

import com.justenoughoritechclient.compat.emi.EmiIntegration;
import com.justenoughoritechclient.compat.jei.JEIPlugin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

import java.util.ArrayList;

/** Only resolve optional mod classes after checking which viewer is installed. */
public final class RecipeViewer {
    private RecipeViewer() {}

    public static void openSteamStation() {
        if (ModList.get().isLoaded("emi") && EmiIntegration.openSteamStation()) return;
        if (ModList.get().isLoaded("jei") && JEIPlugin.isReady()) JEIPlugin.openSteamStation();
        else Minecraft.getInstance().setScreen(new Standalone("steam"));
    }

    public static void openSimulator() { open(false); }
    public static void openAcceleratorSimulator() { open(true); }

    private static void open(boolean accelerator) {
        if (ModList.get().isLoaded("emi") && EmiIntegration.open(accelerator)) return;
        if (ModList.get().isLoaded("jei") && JEIPlugin.isReady()) {
            if (accelerator) JEIPlugin.openAcceleratorSimulator();
            else JEIPlugin.openSimulator();
            return;
        }
        Minecraft.getInstance().setScreen(new Standalone(accelerator ? "accelerator" : "reactor"));
    }

    public static void showRecipe(ItemStack item) {
        if (item == null || item.isEmpty()) return;
        if (ModList.get().isLoaded("emi")) EmiIntegration.showRecipe(item);
        else if (ModList.get().isLoaded("jei")) JEIPlugin.showRecipe(item);
    }

    /** Keep blueprint editing and the hotkey available without a running viewer. */
    private static final class Standalone extends Screen {
        private final String name;
        private SimulatorPanel panel;
        private int left, top;
        Standalone(String name) {
            super(Component.translatable("jei.just_enough_oritech_client." + name + ".category"));
            this.name = name;
        }
        @Override protected void init() {
            boolean accelerator = name.equals("accelerator");
            panel = switch (name) {
                case "steam" -> new SteamWidget();
                case "accelerator" -> new AcceleratorSimulatorWidget();
                default -> new SimulatorWidget();
            };
            left = (width - (accelerator ? AcceleratorSimulatorWidget.displayWidth() : SimulatorWidget.displayWidth())) / 2;
            top = (height - (accelerator ? AcceleratorSimulatorWidget.displayHeight() : SimulatorWidget.displayHeight())) / 2;
        }
        @Override public void tick() { panel.tick(); }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void render(GuiGraphics graphics, int x, int y, float partialTick) {
            super.render(graphics, x, y, partialTick);
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(left, top, 0);
                panel.drawWidget(graphics, x - left, y - top);
            } finally {
                graphics.pose().popPose();
            }
            var tip = new ArrayList<Component>();
            panel.getTooltip(tip::add, x - left, y - top);
            if (!tip.isEmpty()) graphics.renderComponentTooltip(font, tip, x, y);
        }
    }
}
