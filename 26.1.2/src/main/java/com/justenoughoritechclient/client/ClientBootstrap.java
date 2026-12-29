package com.justenoughoritechclient.client;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;

public final class ClientBootstrap {
    private ClientBootstrap() {}
    public static void register(IEventBus modBus) {
        modBus.addListener(ProjectionController::registerKeys);
        NeoForge.EVENT_BUS.addListener(SimulatorWidget::clearViewport);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SimulatorWidget::handlePress);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SimulatorWidget::handleRelease);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SimulatorWidget::handleDrag);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SimulatorWidget::handleScroll);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SimulatorWidget::handleKey);
        NeoForge.EVENT_BUS.addListener(SteamWidget::clearViewport);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SteamWidget::handlePress);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SteamWidget::handleRelease);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SteamWidget::handleDrag);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SteamWidget::handleScroll);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,SteamWidget::handleKey);
        NeoForge.EVENT_BUS.addListener(AcceleratorSimulatorWidget::clearViewport);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,AcceleratorSimulatorWidget::handlePress);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,AcceleratorSimulatorWidget::handleRelease);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,AcceleratorSimulatorWidget::handleDrag);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,AcceleratorSimulatorWidget::handleScroll);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,AcceleratorSimulatorWidget::handleKey);
        NeoForge.EVENT_BUS.addListener(ClientBootstrap::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(ClientRecipes::receive);
        NeoForge.EVENT_BUS.addListener(ClientRecipes::tags);
        NeoForge.EVENT_BUS.addListener(ClientRecipes::update);
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterPictureInPictureRenderersEvent event) ->
                event.register(AssemblyPreview.State.class, AssemblyPreview::new));
    }

    /** The next connection must not inherit the previous server's config, results or simulation. */
    private static void onLoggingOut(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        ClientRecipes.clear();
        ClientRuntimeConfig.reset();
        ProjectionController.onDisconnect();
    }
}
