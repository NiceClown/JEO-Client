package com.justenoughoritechclient.client;

import com.justenoughoritechclient.network.LocalConfigReader;
import com.justenoughoritechclient.network.SteamSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import java.util.List;

/** Consume normal game updates. Never request data from the server or use a previous connection. */
final class ClientRecipes {
    private static List<RecipeHolder<?>> recipes = List.of();
    private static boolean dirty;
    private ClientRecipes() {}

    static void receive(net.neoforged.neoforge.client.event.RecipesReceivedEvent event) {
        // Other mods may send a different subset of recipe types in a separate update.
        var relevant = event.getRecipeTypes().stream()
                .filter(t -> "oritech".equals(net.minecraft.core.registries.BuiltInRegistries.RECIPE_TYPE
                        .getKey(t).getNamespace())).toList();
        if (relevant.isEmpty()) return;
        var next = new java.util.ArrayList<>(recipes);
        next.removeIf(holder -> relevant.contains(holder.value().getType()));
        for (var holder : event.getRecipeMap().values()) {
            if (relevant.contains(holder.value().getType())) next.add(holder);
        }
        recipes = List.copyOf(next);
        dirty = true;
    }

    static void tags(TagsUpdatedEvent.ClientPacketReceived event) {
        dirty = true;
    }

    static void update(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        if (!dirty || client.level == null || client.player == null || client.getConnection() == null) return;
        dirty = false;
        var snapshot = LocalConfigReader.read(recipes);
        var steam = SteamSnapshot.capture(recipes);
        ClientRuntimeConfig.accept(snapshot);
        ClientRuntimeConfig.setSteam(steam);
        com.justenoughoritechclient.JustEnoughOritech.LOGGER.info(
                "Local Oritech {} planner settings, {} fuels, {} coolants, {} collisions, steam available {}",
                snapshot.oritechVersion(),snapshot.fuels().size(),snapshot.coolants().size(),
                snapshot.collisionRecipes().size(),steam.settings()!=null);
    }

    static void clear() {
        dirty = false;
        recipes = List.of();
    }
}
