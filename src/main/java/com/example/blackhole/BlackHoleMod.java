package com.example.blackhole;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;

public class BlackHoleMod implements ModInitializer {
    public static final String MOD_ID = "blackhole";

    public static final ResourceKey<Item> REMOTE_KEY =
            ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(MOD_ID, "black_hole_remote"));

    public static final Item REMOTE = new BlackHoleRemoteItem(new Item.Properties()
            .setId(REMOTE_KEY)
            .stacksTo(1)
            .rarity(Rarity.EPIC));

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.ITEM, REMOTE_KEY, REMOTE);

        ServerTickEvents.END_SERVER_TICK.register(server -> BlackHoleManager.tick());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> BlackHoleManager.reset());
    }
}
