package com.kitlocker;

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
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Client-side kit storage: config/kitlocker/kits.json
 *
 * The file format is unchanged from 1.0.0 ({"kits":[{name, items}|null, ...]}), the array simply
 * grows. Old 5-slot files load as-is.
 */
public final class KitStore {
    /** Total number of kit slots. */
    public static final int SLOTS = 50;
    /** Rows shown per page in the screen. */
    public static final int PAGE_SIZE = 5;
    public static final int PAGES = SLOTS / PAGE_SIZE;
    /** Items per kit: 36 main + 4 armor + offhand. */
    public static final int ITEMS = 41;
    public static final int MAX_NAME = 24;

    private static final String CODE_PREFIX = "KL1:";
    private static final int MAX_CODE_BYTES = 4 * 1024 * 1024;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final JsonObject[] slots = new JsonObject[SLOTS];
    private static boolean loaded = false;
    private static boolean dirty = false;

    private KitStore() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("kitlocker").resolve("kits.json");
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            Path p = file();
            if (!Files.exists(p)) return;
            JsonObject root = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray arr = root.getAsJsonArray("kits");
            for (int i = 0; i < SLOTS && arr != null && i < arr.size(); i++) {
                JsonElement e = arr.get(i);
                slots[i] = e.isJsonObject() ? e.getAsJsonObject() : null;
            }
        } catch (Exception e) {
            System.err.println("[Kit Locker] Could not read kits.json: " + e);
        }
    }

    private static void write() {
        dirty = false;
        try {
            JsonArray arr = new JsonArray();
            for (JsonObject o : slots) arr.add(o == null ? JsonNull.INSTANCE : o);
            JsonObject root = new JsonObject();
            root.add("kits", arr);
            Path p = file();
            Files.createDirectories(p.getParent());
            // write to a temp file first so a crash mid-write can't wipe your kits
            Path tmp = p.resolveSibling("kits.json.tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("[Kit Locker] Could not write kits.json: " + e);
        }
    }

    /** Writes pending in-memory changes (renames) to disk. Cheap if nothing changed. */
    public static void flush() {
        if (dirty) write();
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
        if (slots[slot] == null || !slots[slot].has("name")) return defaultName(slot);
        return slots[slot].get("name").getAsString();
    }

    /** True when the kit still has its automatic "Kit N" name. */
    public static boolean hasDefaultName(int slot) {
        return name(slot).equals(defaultName(slot));
    }

    /** Index of the first free slot, or -1 when all are used. */
    public static int firstEmpty() {
        ensureLoaded();
        for (int i = 0; i < SLOTS; i++) if (slots[i] == null) return i;
        return -1;
    }

    public static int usedCount() {
        ensureLoaded();
        int n = 0;
        for (JsonObject o : slots) if (o != null) n++;
        return n;
    }

    public static String cleanName(String raw, int slot) {
        String n = raw == null ? "" : raw.strip();
        if (n.length() > MAX_NAME) n = n.substring(0, MAX_NAME).strip();
        return n.isEmpty() ? defaultName(slot) : n;
    }

    /**
     * Renames a kit in memory (call {@link #flush()} to persist, so typing doesn't hit the disk on
     * every keystroke).
     */
    public static void rename(int slot, String name) {
        ensureLoaded();
        if (slots[slot] == null) return;
        slots[slot].addProperty("name", cleanName(name, slot));
        dirty = true;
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
        if (slots[slot] == null) return out;
        RegistryOps<JsonElement> ops = RegistryOps.of(JsonOps.INSTANCE, lookup);
        JsonArray items = slots[slot].getAsJsonArray("items");
        if (items != null) {
            for (JsonElement e : items) {
                out.add(ItemStack.OPTIONAL_CODEC.parse(ops, e).result().orElse(ItemStack.EMPTY));
            }
        }
        while (out.size() < ITEMS) out.add(ItemStack.EMPTY);
        return out;
    }

    public static void clear(int slot) {
        ensureLoaded();
        slots[slot] = null;
        write();
    }

    /** Copies a kit into the first free slot. Returns the new slot, or -1 if there is no room. */
    public static int duplicate(int from) {
        ensureLoaded();
        if (slots[from] == null) return -1;
        int to = firstEmpty();
        if (to < 0) return -1;
        JsonObject copy = slots[from].deepCopy();
        String base = name(from);
        String n = base + " 2";
        if (n.length() > MAX_NAME) n = base.substring(0, Math.max(0, MAX_NAME - 2)) + " 2";
        copy.addProperty("name", n);
        slots[to] = copy;
        write();
        return to;
    }

    // ---------------------------------------------------------------- share codes

    /** Turns a kit into a copy-pasteable code ("KL1:..."), or null if the slot is empty. */
    public static String exportCode(int slot) {
        ensureLoaded();
        if (slots[slot] == null) return null;
        return encodeShare(slots[slot]);
    }

    /** Imports a code into the given slot. Returns false when the text is not a valid kit code. */
    public static boolean importCode(int slot, String code) {
        ensureLoaded();
        JsonObject o = decodeShare(code);
        if (o == null) return false;
        o.addProperty("name", cleanName(o.has("name") ? o.get("name").getAsString() : null, slot));
        slots[slot] = o;
        write();
        return true;
    }

    // package-private so they can be unit-tested without Minecraft
    static String encodeShare(JsonObject kit) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
                gz.write(GSON.toJson(compact(kit)).getBytes(StandardCharsets.UTF_8));
            }
            return CODE_PREFIX + Base64.getEncoder().encodeToString(bos.toByteArray());
        } catch (IOException e) {
            return null;
        }
    }

    static JsonObject decodeShare(String code) {
        if (code == null) return null;
        String c = code.strip().replaceAll("\\s+", "");
        if (!c.startsWith(CODE_PREFIX)) return null;
        try {
            byte[] raw = Base64.getDecoder().decode(c.substring(CODE_PREFIX.length()));
            String json = new String(gunzipLimited(raw), StandardCharsets.UTF_8);
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) return null;
            JsonObject o = root.getAsJsonObject();
            if (!o.has("items") || !o.get("items").isJsonArray()) return null;
            JsonArray in = o.getAsJsonArray("items");
            if (in.size() == 0 || in.size() > ITEMS) return null;
            JsonArray items = new JsonArray();
            for (JsonElement e : in) items.add(e.isJsonObject() ? e : new JsonObject());
            JsonObject out = new JsonObject();
            out.addProperty("name", o.has("name") && o.get("name").isJsonPrimitive() ? o.get("name").getAsString() : "");
            out.add("items", items);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static JsonObject compact(JsonObject kit) {
        return kit; // pretty printing is only applied by GSON on write; gzip squeezes the whitespace anyway
    }

    private static byte[] gunzipLimited(byte[] raw) throws IOException {
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(raw))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0, n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_CODE_BYTES) throw new IOException("code too large");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
