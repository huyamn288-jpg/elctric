package com.example;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ExampleMod implements ModInitializer {
	public static final String MOD_ID = "wand-remote";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static final ResourceKey<Item> REMOTE_KEY =
			ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(MOD_ID, "wand_remote"));

	public static final Item WAND_REMOTE = Registry.register(
			BuiltInRegistries.ITEM,
			REMOTE_KEY,
			new WandRemoteItem(new Item.Properties().setId(REMOTE_KEY).stacksTo(1))
	);

	// Part models: cylinder, cube, hand
	public static final Item WAND_CYL = registerPart("wand_cyl");
	public static final Item WAND_CUBE = registerPart("wand_cube");
	public static final Item WAND_HAND = registerPart("wand_hand");

	private static Item registerPart(String name) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(MOD_ID, name));
		return Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key)));
	}

	@Override
	public void onInitialize() {
		ServerTickEvents.END_SERVER_TICK.register(WandAnimation::tick);
		LOGGER.info("Wand Remote loaded!");
	}
}
