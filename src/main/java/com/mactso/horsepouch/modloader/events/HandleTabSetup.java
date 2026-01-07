package com.mactso.horsepouch.modloader.events;

import com.mactso.horsepouch.modloader.items.ModItems;
import com.mactso.horsepouch.modloader.main.Main;

import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;


@Mod.EventBusSubscriber(modid = Main.MODID) // defaults to default Forge bus
public class HandleTabSetup {

	@SubscribeEvent
	public static void handleTabSetup(BuildCreativeModeTabContentsEvent event) {

		if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
			event.accept(ModItems.HORSE_POUCH);
		}

	}
}