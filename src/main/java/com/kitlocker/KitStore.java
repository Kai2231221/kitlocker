package com.kitlocker;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryOps;
import net.minecraft.registry.RegistryWrapper;

/**
 * Client-side kit storage: config/kitlocker/kits.json
 *
 * Format: {"last": n, "kits": [{"name": "...", "items": [41 item objects]} | null, ...]}
 * Older 5/15-slot files load as-is, the array simply grows.
 */
public final class KitStore {
	public static final int SLOTS = 50;
	public static final int PAGE_SIZE = 5;
	public static final int PAGES = SLOTS / PAGE_SIZE;
	/** Items per kit: 36 main + 4 armor + offhand. */
	public static final int ITEMS = 41;
	public static final int MAX_NAME = 24;

	private static final String CODE_PREFIX = "KL1:";
	private static final int MAX_CODE_BYTES = 4 * 1024 * 1024;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final JsonObject[] slots = new JsonObject[SLOTS];
	private static int last = -1;
	private static JsonObject undo = null;
	private static boolean loaded = false;
	private static boolean dirty = false;

	private KitStore() {
	}

	private static Path dir() {
		return FabricLoader.getInstance().getConfigDir().resolve("kitlocker");
	}

	private static Path file() {
		return dir().resolve("kits.json");
	}

	public static Path importDir() {
		return dir().resolve("import");
	}

	private static void ensureLoaded() {
		if (loaded) {
			return;
		}
		loaded = true;
		try {
			Path p = file();
			if (!Files.exists(p)) {
				return;
			}
			JsonObject root = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonArray arr = root.getAsJsonArray("kits");
			for (int i = 0; i < SLOTS && arr != null && i < arr.size(); i++) {
				JsonElement e = arr.get(i);
				slots[i] = e.isJsonObject() ? e.getAsJsonObject() : null;
			}
			if (root.has("last") && root.get("last").isJsonPrimitive()) {
				int l = root.get("last").getAsInt();
				last = l >= 0 && l < SLOTS ? l : -1;
			}
			if (root.has("undo") && root.get("undo").isJsonObject()) {
				undo = root.getAsJsonObject("undo");
			}
		} catch (Exception e) {
			System.err.println("[Kit Locker] Could not read kits.json: " + e);
		}
	}

	private static void write() {
		dirty = false;
		try {
			JsonArray arr = new JsonArray();
			for (JsonObject o : slots) {
				arr.add(o == null ? JsonNull.INSTANCE : o);
			}
			JsonObject root = new JsonObject();
			root.addProperty("last", last);
			if (undo != null) {
				root.add("undo", undo);
			}
			root.add("kits", arr);
			Path p = file();
			Files.createDirectories(p.getParent());
			// keep the previous version as a backup, and write via a temp file so a crash can't wipe your kits
			if (Files.exists(p)) {
				Files.copy(p, p.resolveSibling("kits.json.bak"), StandardCopyOption.REPLACE_EXISTING);
			}
			Path tmp = p.resolveSibling("kits.json.tmp");
			Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
			Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			System.err.println("[Kit Locker] Could not write kits.json: " + e);
		}
	}

	/** Writes pending in-memory changes (renames) to disk. Cheap if nothing changed. */
	public static void flush() {
		if (dirty) {
			write();
		}
	}

	public static boolean isEmpty(int slot) {
		ensureLoaded();
		return slots[slot] == null;
	}

	public static String defaultName(int slot) {
		return "Kit " + (slot + 1);
	}

	public static String name(int slot) {
		ensureLoaded();
		if (slots[slot] == null || !slots[slot].has("name")) {
			return defaultName(slot);
		}
		return slots[slot].get("name").getAsString();
	}

	/** Index of the first free slot, or -1 when all are used. */
	public static int firstEmpty() {
		ensureLoaded();
		for (int i = 0; i < SLOTS; i++) {
			if (slots[i] == null) {
				return i;
			}
		}
		return -1;
	}

	public static int usedCount() {
		ensureLoaded();
		int n = 0;
		for (JsonObject o : slots) {
			if (o != null) {
				n++;
			}
		}
		return n;
	}

	public static String cleanName(String raw, int slot) {
		String n = raw == null ? "" : raw.strip();
		if (n.length() > MAX_NAME) {
			n = n.substring(0, MAX_NAME).strip();
		}
		return n.isEmpty() ? defaultName(slot) : n;
	}

	/** Renames in memory (call flush() to persist, so typing doesn't hit the disk on every keystroke). */
	public static void rename(int slot, String name) {
		ensureLoaded();
		if (slots[slot] == null) {
			return;
		}
		slots[slot].addProperty("name", cleanName(name, slot));
		dirty = true;
	}

	/** Slot of the last kit that was loaded, or -1. */
	public static int last() {
		ensureLoaded();
		return last;
	}

	public static void setLast(int slot) {
		ensureLoaded();
		if (last != slot) {
			last = slot;
			write();
		}
	}

	public static void save(int slot, String name, List<ItemStack> stacks, RegistryWrapper.WrapperLookup lookup) {
		ensureLoaded();
		slots[slot] = encode(cleanName(name, slot), stacks, lookup);
		write();
	}

	private static JsonObject encode(String name, List<ItemStack> stacks, RegistryWrapper.WrapperLookup lookup) {
		RegistryOps<JsonElement> ops = RegistryOps.of(JsonOps.INSTANCE, lookup);
		JsonArray items = new JsonArray();
		for (ItemStack s : stacks) {
			JsonElement e = ItemStack.OPTIONAL_CODEC.encodeStart(ops, s).result().orElse(new JsonObject());
			items.add(e);
		}
		JsonObject o = new JsonObject();
		o.addProperty("name", name);
		o.add("items", items);
		return o;
	}

	public static List<ItemStack> read(int slot, RegistryWrapper.WrapperLookup lookup) {
		ensureLoaded();
		List<ItemStack> out = new ArrayList<>();
		if (slots[slot] == null) {
			return out;
		}
		RegistryOps<JsonElement> ops = RegistryOps.of(JsonOps.INSTANCE, lookup);
		JsonArray items = slots[slot].getAsJsonArray("items");
		if (items != null) {
			for (JsonElement e : items) {
				if (out.size() >= ITEMS) {
					break;
				}
				out.add(ItemStack.OPTIONAL_CODEC.parse(ops, e).result().orElse(ItemStack.EMPTY));
			}
		}
		while (out.size() < ITEMS) {
			out.add(ItemStack.EMPTY);
		}
		return out;
	}

	public static void clear(int slot) {
		ensureLoaded();
		slots[slot] = null;
		if (last == slot) {
			last = -1;
		}
		write();
	}

	/** Swaps two kit slots (used by MOVE UP / MOVE DOWN). */
	public static void swap(int a, int b) {
		ensureLoaded();
		JsonObject t = slots[a];
		slots[a] = slots[b];
		slots[b] = t;
		if (last == a) {
			last = b;
		} else if (last == b) {
			last = a;
		}
		write();
	}

	// ---- undo snapshot: the inventory as it was just before the last load ----

	public static boolean hasUndo() {
		ensureLoaded();
		return undo != null;
	}

	public static void saveUndo(List<ItemStack> stacks, RegistryWrapper.WrapperLookup lookup) {
		ensureLoaded();
		undo = encode("Undo", stacks, lookup);
		write();
	}

	public static List<ItemStack> readUndo(RegistryWrapper.WrapperLookup lookup) {
		ensureLoaded();
		List<ItemStack> out = new ArrayList<>();
		if (undo == null) {
			return out;
		}
		RegistryOps<JsonElement> ops = RegistryOps.of(JsonOps.INSTANCE, lookup);
		JsonArray items = undo.getAsJsonArray("items");
		if (items != null) {
			for (JsonElement e : items) {
				if (out.size() >= ITEMS) {
					break;
				}
				out.add(ItemStack.OPTIONAL_CODEC.parse(ops, e).result().orElse(ItemStack.EMPTY));
			}
		}
		while (out.size() < ITEMS) {
			out.add(ItemStack.EMPTY);
		}
		return out;
	}

	/** Copies a kit into the first free slot. Returns the new slot, or -1 if there is no room. */
	public static int duplicate(int from) {
		ensureLoaded();
		if (slots[from] == null) {
			return -1;
		}
		int to = firstEmpty();
		if (to < 0) {
			return -1;
		}
		JsonObject copy = slots[from].deepCopy();
		String base = name(from);
		String n = base + " 2";
		if (n.length() > MAX_NAME) {
			n = base.substring(0, Math.max(0, MAX_NAME - 2)) + " 2";
		}
		copy.addProperty("name", n);
		slots[to] = copy;
		write();
		return to;
	}

	// ---------------------------------------------------------------- share codes

	/** Turns a kit into a copy-pasteable code ("KL1:..."), or null if the slot is empty. */
	public static String exportCode(int slot) {
		ensureLoaded();
		if (slots[slot] == null) {
			return null;
		}
		return encodeShare(slots[slot]);
	}

	/** Imports a code into the given slot. Returns false when the text is not a valid kit code. */
	public static boolean importCode(int slot, String code) {
		ensureLoaded();
		JsonObject o = decodeShare(code);
		if (o == null) {
			return false;
		}
		o.addProperty("name", cleanName(o.has("name") ? o.get("name").getAsString() : null, slot));
		slots[slot] = o;
		write();
		return true;
	}

	static String encodeShare(JsonObject kit) {
		try {
			ByteArrayOutputStream bos = new ByteArrayOutputStream();
			try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
				gz.write(new Gson().toJson(kit).getBytes(StandardCharsets.UTF_8));
			}
			return CODE_PREFIX + Base64.getEncoder().encodeToString(bos.toByteArray());
		} catch (IOException e) {
			return null;
		}
	}

	static JsonObject decodeShare(String code) {
		if (code == null) {
			return null;
		}
		String c = code.strip().replaceAll("\\s+", "");
		if (!c.startsWith(CODE_PREFIX)) {
			return null;
		}
		try {
			byte[] raw = Base64.getDecoder().decode(c.substring(CODE_PREFIX.length()));
			String json = new String(gunzipLimited(raw), StandardCharsets.UTF_8);
			JsonElement root = JsonParser.parseString(json);
			if (!root.isJsonObject()) {
				return null;
			}
			return normalizeKit(root.getAsJsonObject());
		} catch (Exception e) {
			return null;
		}
	}

	/** Returns a clean {name, items} copy of a kit object, or null if it has no usable items array. */
	static JsonObject normalizeKit(JsonObject o) {
		if (o == null || !o.has("items") || !o.get("items").isJsonArray()) {
			return null;
		}
		JsonArray in = o.getAsJsonArray("items");
		if (in.size() == 0 || in.size() > ITEMS) {
			return null;
		}
		JsonArray items = new JsonArray();
		for (JsonElement e : in) {
			items.add(e.isJsonObject() ? e : new JsonObject());
		}
		JsonObject out = new JsonObject();
		out.addProperty("name", o.has("name") && o.get("name").isJsonPrimitive() ? o.get("name").getAsString() : "");
		out.add("items", items);
		return out;
	}

	private static byte[] gunzipLimited(byte[] raw) throws IOException {
		try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(raw))) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buf = new byte[8192];
			int total = 0;
			int n;
			while ((n = in.read(buf)) > 0) {
				total += n;
				if (total > MAX_CODE_BYTES) {
					throw new IOException("code too large");
				}
				out.write(buf, 0, n);
			}
			return out.toByteArray();
		}
	}

	// ---------------------------------------------------------------- import folder

	public record ImportResult(int imported, int files, int failedFiles, boolean full, int firstSlot) {
	}

	/**
	 * Imports every .json / .txt file in config/kitlocker/import into free slots.
	 * Fully imported files are moved to import/done so they are never imported twice.
	 */
	public static ImportResult importFolder() {
		ensureLoaded();
		Path dir = importDir();
		try {
			Files.createDirectories(dir);
		} catch (IOException e) {
			return new ImportResult(0, 0, 0, false, -1);
		}
		int imported = 0;
		int files = 0;
		int failed = 0;
		int first = -1;
		boolean full = false;
		try (Stream<Path> stream = Files.list(dir)) {
			List<Path> list = stream
					.filter(Files::isRegularFile)
					.filter(p -> {
						String f = p.getFileName().toString().toLowerCase();
						return f.endsWith(".json") || f.endsWith(".txt");
					})
					.sorted()
					.toList();
			for (Path p : list) {
				List<JsonObject> kits;
				try {
					kits = KitImporters.parse(Files.readString(p, StandardCharsets.UTF_8));
				} catch (Exception e) {
					kits = List.of();
				}
				if (kits.isEmpty()) {
					failed++;
					continue;
				}
				files++;
				int placed = 0;
				for (JsonObject k : kits) {
					int to = firstEmpty();
					if (to < 0) {
						full = true;
						break;
					}
					k.addProperty("name", cleanName(k.has("name") ? k.get("name").getAsString() : null, to));
					slots[to] = k;
					if (first < 0) {
						first = to;
					}
					placed++;
				}
				imported += placed;
				if (placed == kits.size()) {
					try {
						Path done = dir.resolve("done");
						Files.createDirectories(done);
						Files.move(p, done.resolve(p.getFileName()), StandardCopyOption.REPLACE_EXISTING);
					} catch (IOException ignored) {
						// leave it in place if it can't be moved
					}
				}
				if (full) {
					break;
				}
			}
		} catch (IOException ignored) {
			// unreadable folder: report what we have
		}
		if (imported > 0) {
			write();
		}
		return new ImportResult(imported, files, failed, full, first);
	}
}
