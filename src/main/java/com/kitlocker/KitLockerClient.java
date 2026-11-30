package com.kitlocker;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

public class KitLockerClient implements ClientModInitializer {
	private static KeyBinding openKey;
	private static KeyBinding quickKey;

	@Override
	public void onInitializeClient() {
		KeyBinding.Category category = KeyBinding.Category.create(Identifier.of(KitLocker.MOD_ID, "main"));
		openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.kitlocker.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, category));
		// unbound by default: set it in Controls > Kit Locker
		quickKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.kitlocker.quick_load", InputUtil.Type.KEYSYM, InputUtil.UNKNOWN_KEY.getCode(), category));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openKey.wasPressed()) {
				if (client.player != null && client.currentScreen == null) {
					client.setScreen(new KitScreen());
				}
			}
			while (quickKey.wasPressed()) {
				if (client.player == null || client.world == null || client.currentScreen != null) {
					continue;
				}
				int slot = KitStore.last();
				if (slot < 0 || KitStore.isEmpty(slot)) {
					client.player.sendMessage(
							Text.literal("No kit loaded yet - open Kit Locker and load one first"), true);
					continue;
				}
				String err = loadKit(client, slot, KitStore.read(slot, client.world.getRegistryManager()),
						KitApplier.MODE_ALL);
				if (err != null) {
					client.player.sendMessage(Text.literal(err), true);
				}
			}
		});
	}

	/** Sends a kit to the server. Returns an error message, or null when it was sent. */
	public static String loadKit(MinecraftClient client, int slot, List<ItemStack> stacks, int mode) {
		if (stacks.isEmpty()) {
			return "That kit is empty";
		}
		if (!ClientPlayNetworking.canSend(LoadKitPayload.ID)) {
			return "This server doesn't have Kit Locker installed";
		}
		ClientPlayNetworking.send(new LoadKitPayload(new ArrayList<>(stacks), mode));
		KitStore.setLast(slot);
		return null;
	}
}
