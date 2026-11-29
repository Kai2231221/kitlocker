package com.kitlocker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryOps;
import net.minecraft.registry.RegistryWrapper;

/** Client-side kit storage: .minecraft/config/kitlocker/kits.json */
public final class KitStore {
	public static final int SLOTS = 5;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final JsonObject[] slots = new JsonObject[SLOTS];
	private static boolean loaded = false;

	private KitStore() {
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("kitlocker").resolve("kits.json");
	}

	private static void ensureLoaded() {
		if (loaded) {
			return;
		}
		loaded = true;
		try {
			Path f = file();
			if (!Files.exists(f)) {
				return;
			}
			JsonObject root = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonArray arr = root.getAsJsonArray("kits");
			for (int i = 0; i < SLOTS && arr != null && i < arr.size(); i++) {
				JsonElement e = arr.get(i);
				slots[i] = e.isJsonObject() ? e.getAsJsonObject() : null;
			}
		} catch (Exception ex) {
			System.err.println("[Kit Locker] Could not read kits.json: " + ex);
		}
	}

	private static void write() {
		try {
			JsonArray arr = new JsonArray();
			for (JsonObject s : slots) {
				arr.add(s == null ? com.google.gson.JsonNull.INSTANCE : s);
			}
			JsonObject root = new JsonObject();
			root.add("kits", arr);
			Path f = file();
			Files.createDirectories(f.getParent());
			Files.writeString(f, GSON.toJson(root), StandardCharsets.UTF_8);
		} catch (IOException ex) {
			System.err.println("[Kit Locker] Could not write kits.json: " + ex);
		}
	}

	public static boolean isEmpty(int slot) {
		ensureLoaded();
		return slots[slot] == null;
	}

	public static String name(int slot) {
		ensureLoaded();
		if (slots[slot] == null || !slots[slot].has("name")) {
			return "Kit " + (slot + 1);
		}
		return slots[slot].get("name").getAsString();
	}

	public static void save(int slot, String name, List<ItemStack> stacks, RegistryWrapper.WrapperLookup registries) {
		ensureLoaded();
		RegistryOps<JsonElement> ops = RegistryOps.of(JsonOps.INSTANCE, registries);
		JsonArray items = new JsonArray();
		for (ItemStack stack : stacks) {
			JsonElement encoded = ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack).result().orElse(new JsonObject());
			items.add(encoded);
		}
		JsonObject kit = new JsonObject();
		kit.addProperty("name", name);
		kit.add("items", items);
		slots[slot] = kit;
		write();
	}

	public static List<ItemStack> read(int slot, RegistryWrapper.WrapperLookup registries) {
		ensureLoaded();
		List<ItemStack> out = new ArrayList<>();
		if (slots[slot] == null) {
			return out;
		}
		RegistryOps<JsonElement> ops = RegistryOps.of(JsonOps.INSTANCE, registries);
		JsonArray items = slots[slot].getAsJsonArray("items");
		for (JsonElement e : items) {
			out.add(ItemStack.OPTIONAL_CODEC.parse(ops, e).result().orElse(ItemStack.EMPTY));
		}
		while (out.size() < KitApplier.SLOTS) {
			out.add(ItemStack.EMPTY);
		}
		return out;
	}

	public static void clear(int slot) {
		ensureLoaded();
		slots[slot] = null;
		write();
	}
}
