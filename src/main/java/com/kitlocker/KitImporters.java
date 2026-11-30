package com.kitlocker;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Turns the text of a dropped-in file into Kit Locker kits ({name, items[]} objects whose items are
 * in Minecraft's standard item JSON). Formats from other mods plug in here as extra "try" steps.
 */
final class KitImporters {
	private KitImporters() {
	}

	static List<JsonObject> parse(String text) {
		String t = text == null ? "" : text.strip();
		List<JsonObject> out = new ArrayList<>();
		if (t.isEmpty()) {
			return out;
		}

		// 1) Kit Locker share codes, one per line ("KL1:...")
		if (t.contains("KL1:")) {
			for (String line : t.split("\\R")) {
				JsonObject o = KitStore.decodeShare(line.strip());
				if (o != null) {
					out.add(o);
				}
			}
			if (!out.isEmpty()) {
				return out;
			}
		}

		// 2) Kit Locker's own kits.json, a single kit, or a plain array of kits
		try {
			JsonElement root = JsonParser.parseString(t);
			if (root.isJsonObject()) {
				JsonObject o = root.getAsJsonObject();
				if (o.has("kits") && o.get("kits").isJsonArray()) {
					for (JsonElement e : o.getAsJsonArray("kits")) {
						addKit(out, e);
					}
				} else {
					addKit(out, o);
				}
			} else if (root.isJsonArray()) {
				for (JsonElement e : root.getAsJsonArray()) {
					addKit(out, e);
				}
			}
		} catch (Exception ignored) {
			// not JSON
		}
		return out;
	}

	private static void addKit(List<JsonObject> out, JsonElement e) {
		if (e != null && e.isJsonObject()) {
			JsonObject k = KitStore.normalizeKit(e.getAsJsonObject());
			if (k != null) {
				out.add(k);
			}
		}
	}
}
