package com.kitlocker;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Kit Locker screen.
 *
 * LIST mode : 5 kits per page, 10 pages (50 kits). Click a kit to open it.
 * VIEW mode : the whole kit laid out like an inventory, rename field, load / overwrite / copy
 *             code / duplicate / delete.
 *
 * Look & feel (colours, letterbox bars, fade-in, spaced caps, gold accent) is unchanged from 1.0.0.
 */
public class KitScreen extends Screen {
    // ---- layout (same as 1.0.0) ------------------------------------------------------------
    private static final int ROW_W = 340;
    private static final int ROW_H = 26;
    private static final int GAP = 5;
    private static final int BTN_W = 46;
    private static final int MAX_ICONS = 4;
    private static final int ROWS = KitStore.PAGE_SIZE;

    // ---- theme (same as 1.0.0) -------------------------------------------------------------
    private static final int WHITE = 0xEDE6D6;
    private static final int MUTED = 0x8A8478;
    private static final int ACCENT = 0xD8B06A;

    private static final long CONFIRM_MS = 3000L;

    private enum Mode { LIST, VIEW }

    /** Remembers the page between openings. */
    private static int lastPage = 0;

    private final List<List<ItemStack>> cache = new ArrayList<>();

    // list widgets
    private final ButtonWidget[] storeBtn = new ButtonWidget[ROWS];
    private final ButtonWidget[] loadBtn = new ButtonWidget[ROWS];
    private final ButtonWidget[] clearBtn = new ButtonWidget[ROWS];
    private final ButtonWidget[] openBtn = new ButtonWidget[ROWS];
    private ButtonWidget prevBtn, nextBtn, pasteBtn;

    // view widgets
    private static final int V_LOAD = 0, V_STORE = 1, V_COPY = 2, V_DUPE = 3, V_DELETE = 4, V_BACK = 5;
    private final ButtonWidget[] viewBtn = new ButtonWidget[6];
    private TextFieldWidget nameField;
    private boolean suppressRename = false;

    private Mode mode = Mode.LIST;
    private int page = lastPage;
    private int viewSlot = -1;

    private long openedAt;
    /** When the fade-out started, or -1 while the screen is open. */
    private long closingAt = -1;
    private static final float CLOSE_MS = 350f;
    private int x0, y0;

    private String status = "";
    private long statusAt;

    // two-click confirmation (overwrite / delete)
    private String armedKind = "";
    private int armedSlot = -1;
    private long armedAt;

    public KitScreen() {
        super(Text.translatable("screen.kitlocker.title"));
        for (int i = 0; i < KitStore.SLOTS; i++) cache.add(null);
        this.openedAt = Util.getMeasuringTimeMs();
    }

    // ============================================================================================
    // setup
    // ============================================================================================

    @Override
    protected void init() {
        int contentH = 150;
        int bar = (int) (this.height * 0.12f);
        this.x0 = (this.width - ROW_W) / 2;
        this.y0 = Math.max(bar + 38, (this.height - contentH) / 2 + 8);

        // ---- list ----
        for (int i = 0; i < ROWS; i++) {
            final int row = i;
            int y = y0 + i * (ROW_H + GAP);
            int right = x0 + ROW_W;
            clearBtn[i] = invisible(right - 16, y, 16, ROW_H, () -> onClear(slotOf(row)));
            loadBtn[i] = invisible(right - 16 - BTN_W - 4, y, BTN_W, ROW_H, () -> onLoad(slotOf(row)));
            storeBtn[i] = invisible(right - 16 - 100, y, BTN_W, ROW_H, () -> onStore(slotOf(row)));
            openBtn[i] = invisible(x0, y, 222, ROW_H, () -> openView(slotOf(row)));
        }
        int right = x0 + ROW_W;
        int navY = y0 - 33;
        String pageLabel = pageLabel();
        int lw = this.textRenderer.getWidth(pageLabel);
        nextBtn = invisible(right - 12, navY, 12, 13, () -> turnPage(1));
        prevBtn = invisible(right - 16 - lw - 4 - 12, navY, 12, 13, () -> turnPage(-1));
        pasteBtn = invisible(x0, navY, 64, 13, this::onPaste);

        // ---- view ----
        int gy = y0 + 34;
        int rx = x0 + 178;
        for (int k = 0; k < viewBtn.length; k++) {
            final int which = k;
            viewBtn[k] = invisible(rx, gy + 16 + k * 18, 162, 16, () -> onViewButton(which));
        }
        nameField = new TextFieldWidget(this.textRenderer, x0 + 50, y0 + 9, ROW_W - 50 - 46, 12, Text.empty());
        nameField.setDrawsBackground(false);
        nameField.setMaxLength(KitStore.MAX_NAME);
        nameField.setEditableColor(0xFF000000 | WHITE);
        nameField.setChangedListener(this::onNameChanged);
        this.addDrawableChild(nameField);

        if (mode == Mode.VIEW) {
            if (viewSlot < 0 || KitStore.isEmpty(viewSlot)) {
                mode = Mode.LIST;
            } else {
                setNameText(KitStore.name(viewSlot));
            }
        }
        applyMode();
        refresh();
    }

    private ButtonWidget invisible(int x, int y, int w, int h, Runnable action) {
        ButtonWidget b = ButtonWidget.builder(Text.empty(), btn -> {
                    if (closingAt < 0) action.run(); // ignore clicks while fading out
                })
                .dimensions(x, y, w, h)
                .build();
        b.setAlpha(0f);
        this.addDrawableChild(b);
        return b;
    }

    private void applyMode() {
        boolean list = mode == Mode.LIST;
        for (int i = 0; i < ROWS; i++) {
            storeBtn[i].visible = list;
            loadBtn[i].visible = list;
            clearBtn[i].visible = list;
            openBtn[i].visible = list;
        }
        prevBtn.visible = list;
        nextBtn.visible = list;
        pasteBtn.visible = list;
        for (ButtonWidget b : viewBtn) b.visible = !list;
        nameField.visible = !list;
        nameField.active = !list;
        if (list) {
            this.setFocused(null);
        } else {
            this.setFocused(nameField);
        }
    }

    private void refresh() {
        for (int i = 0; i < ROWS; i++) {
            boolean empty = KitStore.isEmpty(slotOf(i));
            loadBtn[i].active = !empty;
            clearBtn[i].active = !empty;
            openBtn[i].active = !empty;
        }
        prevBtn.active = page > 0;
        nextBtn.active = page < KitStore.PAGES - 1;
    }

    private int slotOf(int row) {
        return page * ROWS + row;
    }

    private String pageLabel() {
        return String.format("%02d / %02d", page + 1, KitStore.PAGES);
    }

    // ============================================================================================
    // state helpers
    // ============================================================================================

    private void say(String s) {
        this.status = s;
        this.statusAt = Util.getMeasuringTimeMs();
    }

    private void invalidate(int slot) {
        cache.set(slot, null);
    }

    private List<ItemStack> kit(int slot) {
        if (KitStore.isEmpty(slot)) return List.of();
        List<ItemStack> k = cache.get(slot);
        if (k == null) {
            k = KitStore.read(slot, this.client.world.getRegistryManager());
            cache.set(slot, k);
        }
        return k;
    }

    /** First click arms, second click within 3 s confirms. */
    private boolean confirm(String kind, int slot, String hint) {
        if (isArmed(kind, slot)) {
            armedKind = "";
            armedSlot = -1;
            return true;
        }
        armedKind = kind;
        armedSlot = slot;
        armedAt = Util.getMeasuringTimeMs();
        say(hint);
        return false;
    }

    private boolean isArmed(String kind, int slot) {
        return armedSlot == slot && armedKind.equals(kind) && Util.getMeasuringTimeMs() - armedAt < CONFIRM_MS;
    }

    private void disarm() {
        armedKind = "";
        armedSlot = -1;
    }

    /** Starts the fade-out; the screen really closes at the end of it (see render). */
    private void forceClose() {
        KitStore.flush();
        lastPage = page;
        if (closingAt < 0) closingAt = Util.getMeasuringTimeMs();
    }

    // ============================================================================================
    // actions
    // ============================================================================================

    private void turnPage(int delta) {
        int np = MathHelper.clamp(page + delta, 0, KitStore.PAGES - 1);
        if (np == page) return;
        page = np;
        lastPage = np;
        disarm();
        // the nav buttons are positioned from the page label width
        this.clearAndInit();
    }

    private void openView(int slot) {
        if (KitStore.isEmpty(slot)) return;
        disarm();
        viewSlot = slot;
        mode = Mode.VIEW;
        setNameText(KitStore.name(slot));
        applyMode();
        refresh();
    }

    private void backToList() {
        KitStore.flush();
        disarm();
        mode = Mode.LIST;
        if (viewSlot >= 0) {
            page = viewSlot / ROWS;
            lastPage = page;
        }
        viewSlot = -1;
        this.clearAndInit();
    }

    private void setNameText(String text) {
        suppressRename = true;
        nameField.setText(text);
        suppressRename = false;
    }

    private void onNameChanged(String text) {
        if (suppressRename || viewSlot < 0 || mode != Mode.VIEW) return;
        KitStore.rename(viewSlot, text);
    }

    private void onViewButton(int which) {
        if (viewSlot < 0) return;
        switch (which) {
            case V_LOAD -> onLoad(viewSlot);
            case V_STORE -> onStore(viewSlot);
            case V_COPY -> onCopy(viewSlot);
            case V_DUPE -> onDuplicate(viewSlot);
            case V_DELETE -> onClear(viewSlot);
            case V_BACK -> backToList();
            default -> { }
        }
    }

    private void onStore(int slot) {
        boolean exists = !KitStore.isEmpty(slot);
        if (exists && !confirm("store", slot, "Click again to overwrite kit " + (slot + 1))) return;

        PlayerInventory inv = this.client.player.getInventory();
        List<ItemStack> stacks = new ArrayList<>();
        boolean any = false;
        for (int i = 0; i < KitStore.ITEMS; i++) {
            ItemStack s = i < inv.size() ? inv.getStack(i).copy() : ItemStack.EMPTY;
            if (!s.isEmpty()) any = true;
            stacks.add(s);
        }
        if (!any) {
            say("Nothing to store - your inventory is empty");
            return;
        }
        // keep a custom name when overwriting
        String name = exists ? KitStore.name(slot) : KitStore.defaultName(slot);
        KitStore.save(slot, name, stacks, this.client.world.getRegistryManager());
        invalidate(slot);
        refresh();
        say("Kit " + (slot + 1) + " stored");
    }

    private void onLoad(int slot) {
        if (!ClientPlayNetworking.canSend(LoadKitPayload.ID)) {
            say("This server doesn't have Kit Locker installed");
            return;
        }
        ClientPlayNetworking.send(new LoadKitPayload(new ArrayList<>(kit(slot))));
        forceClose();
    }

    private void onClear(int slot) {
        if (KitStore.isEmpty(slot)) return;
        if (!confirm("clear", slot, "Click again to delete kit " + (slot + 1))) return;
        KitStore.clear(slot);
        invalidate(slot);
        say("Kit " + (slot + 1) + " cleared");
        if (mode == Mode.VIEW) {
            backToList();
        } else {
            refresh();
        }
    }

    private void onCopy(int slot) {
        String code = KitStore.exportCode(slot);
        if (code == null) {
            say("Nothing to copy");
            return;
        }
        this.client.keyboard.setClipboard(code);
        say("Kit code copied - paste it to share");
    }

    private void onPaste() {
        int target = KitStore.firstEmpty();
        if (target < 0) {
            say("All " + KitStore.SLOTS + " kit slots are full");
            return;
        }
        String clip = this.client.keyboard.getClipboard();
        if (!KitStore.importCode(target, clip)) {
            say("Clipboard has no kit code");
            return;
        }
        invalidate(target);
        page = target / ROWS;
        lastPage = page;
        say("Kit code imported into kit " + (target + 1));
        this.clearAndInit();
    }

    private void onDuplicate(int slot) {
        int to = KitStore.duplicate(slot);
        if (to < 0) {
            say("All " + KitStore.SLOTS + " kit slots are full");
            return;
        }
        invalidate(to);
        say("Copied to kit " + (to + 1));
    }

    // ============================================================================================
    // screen hooks
    // ============================================================================================

    @Override
    public boolean shouldPause() {
        return false;
    }

    /** ESC: VIEW goes back to the list, LIST closes. */
    @Override
    public void close() {
        KitStore.flush();
        if (mode == Mode.VIEW) {
            backToList();
            return;
        }
        forceClose();
    }

    // no @Override on purpose: these never break the build if a signature moves between versions
    public void removed() {
        KitStore.flush();
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (mode == Mode.LIST && verticalAmount != 0) {
            turnPage(verticalAmount > 0 ? -1 : 1);
            return true;
        }
        return false;
    }

    @Override
    public void renderBackground(DrawContext g, int mouseX, int mouseY, float delta) {
        // intentionally empty: we draw our own backdrop (no vanilla blur/dirt)
    }

    // ============================================================================================
    // drawing helpers
    // ============================================================================================

    private static int col(int rgb, float a) {
        int alpha = MathHelper.clamp((int) (a * 255f), 0, 255);
        return (alpha << 24) | (rgb & 0xFFFFFF);
    }

    private void txt(DrawContext g, String s, int x, int y, int color) {
        if ((color >>> 24) < 8) return;
        g.drawText(this.textRenderer, s, x, y, color, false);
    }

    private void ctxt(DrawContext g, String s, int cx, int y, int color) {
        txt(g, s, cx - this.textRenderer.getWidth(s) / 2, y, color);
    }

    private static String spaced(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            sb.append(s.charAt(i));
            if (i < s.length() - 1) sb.append(' ');
        }
        return sb.toString();
    }

    /** Spaced caps like 1.0.0 when it fits, otherwise plain caps, otherwise cut with "..". */
    private String fitName(String name, int maxW) {
        String up = name.toUpperCase();
        String sp = spaced(up).replace("K I T", "KIT");
        if (this.textRenderer.getWidth(sp) <= maxW) return sp;
        if (this.textRenderer.getWidth(up) <= maxW) return up;
        String cut = up;
        while (cut.length() > 1 && this.textRenderer.getWidth(cut + "..") > maxW) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "..";
    }

    /** Inventory order used for the little row icons: armor, offhand, then hotbar + main. */
    private List<ItemStack> preview(int slot) {
        List<ItemStack> k = kit(slot);
        List<ItemStack> out = new ArrayList<>();
        if (k.isEmpty()) return out;
        int[] order = new int[KitStore.ITEMS];
        int n = 0;
        for (int i = 39; i >= 36; i--) order[n++] = i;
        order[n++] = 40;
        for (int i = 0; i < 36; i++) order[n++] = i;
        for (int idx : order) {
            if (idx < k.size() && !k.get(idx).isEmpty()) out.add(k.get(idx));
        }
        return out;
    }

    private int itemCount(int slot) {
        int n = 0;
        for (ItemStack s : kit(slot)) if (!s.isEmpty()) n++;
        return n;
    }

    /** Text button in the 1.0.0 style: cream text, gold + underline on hover. */
    private void button(DrawContext g, ButtonWidget b, String label, float a, int baseRgb, float baseA, boolean forceAccent) {
        if (!b.visible) return;
        boolean hover = b.isHovered() && b.active;
        int c;
        if (!b.active) c = col(MUTED, 0.35f * a);
        else if (hover || forceAccent) c = col(ACCENT, a);
        else c = col(baseRgb, baseA * a);
        int cx = b.getX() + b.getWidth() / 2;
        int ty = b.getY() + (b.getHeight() - 8) / 2;
        ctxt(g, label, cx, ty, c);
        if (hover || forceAccent && b.active) {
            int w = this.textRenderer.getWidth(label);
            g.fill(cx - w / 2, ty + 10, cx + w / 2, ty + 11, col(ACCENT, a));
        }
    }

    private void button(DrawContext g, ButtonWidget b, String label, float a) {
        button(g, b, label, a, WHITE, 0.85f, false);
    }

    /** A full-width action row for the VIEW column (same fill + gold edge as the kit rows). */
    private void panelButton(DrawContext g, ButtonWidget b, String label, float a, boolean armed) {
        boolean hover = b.isHovered() && b.active;
        g.fill(b.getX(), b.getY(), b.getX() + b.getWidth(), b.getY() + b.getHeight(), col(0xFFFFFF, (hover ? 0.09f : 0.04f) * a));
        g.fill(b.getX(), b.getY(), b.getX() + 2, b.getY() + b.getHeight(), col(ACCENT, (hover || armed ? 1f : 0.55f) * a));
        button(g, b, label, a, WHITE, 0.85f, armed);
    }

    // ============================================================================================
    // render
    // ============================================================================================

    @Override
    public void render(DrawContext g, int mx, int my, float delta) {
        float t = MathHelper.clamp((Util.getMeasuringTimeMs() - openedAt) / 700f, 0f, 1f);
        float e = 1f - (1f - t) * (1f - t) * (1f - t);

        // fade-out: mirror of the fade-in, then actually close
        if (closingAt >= 0) {
            float c = (Util.getMeasuringTimeMs() - closingAt) / CLOSE_MS;
            if (c >= 1f) {
                this.client.setScreen(null);
                return;
            }
            e *= 1f - c * c * (3f - 2f * c); // smoothstep, 1 -> 0
        }

        // backdrop + letterbox bars
        g.fill(0, 0, this.width, this.height, col(0x000000, 0.74f * e));
        int bar = (int) (this.height * 0.12f * e);
        g.fill(0, 0, this.width, bar, 0xFF000000);
        g.fill(0, this.height - bar, this.width, this.height, 0xFF000000);
        g.fill(0, bar, this.width, bar + 1, col(ACCENT, 0.35f * e));
        g.fill(0, this.height - bar - 1, this.width, this.height - bar, col(ACCENT, 0.35f * e));

        // the rename field's panel has to sit *under* the text field widget
        if (mode == Mode.VIEW) drawNamePanel(g, e);

        super.render(g, mx, my, delta);

        // title
        ctxt(g, spaced("KIT LOCKER"), this.width / 2, y0 - 30, col(WHITE, e));
        int half = 24;
        g.fill(this.width / 2 - half, y0 - 17, this.width / 2 + half, y0 - 16, col(ACCENT, e));

        if (mode == Mode.LIST) {
            drawList(g, mx, my, e);
        } else {
            drawView(g, mx, my, e);
        }

        // footer
        boolean creative = this.client != null && this.client.player != null && this.client.player.isCreative();
        String hint;
        if (mode == Mode.VIEW) hint = "RENAME ABOVE  -  CHANGES SAVE AUTOMATICALLY";
        else hint = creative ? "CREATIVE  -  LOAD SPAWNS THE KIT EXACTLY" : "LOAD REARRANGES THE ITEMS YOU ALREADY CARRY";
        ctxt(g, hint, this.width / 2, this.height - bar - 26, col(MUTED, 0.8f * e));

        long age = Util.getMeasuringTimeMs() - statusAt;
        if (!status.isEmpty() && age < 2500) {
            float sa = age > 1800 ? 1f - (age - 1800) / 700f : 1f;
            ctxt(g, status, this.width / 2, this.height - bar - 14, col(ACCENT, sa));
        }

        ctxt(g, mode == Mode.VIEW ? "ESC TO GO BACK" : "ESC TO CLOSE", this.width / 2,
                this.height - bar + Math.max(4, bar / 2 - 4), col(MUTED, 0.6f * e));
    }

    // ---- LIST ----------------------------------------------------------------------------------

    private void drawList(DrawContext g, int mx, int my, float e) {
        // header: paste (left) + page switcher (right)
        button(g, pasteBtn, "PASTE KIT", e, MUTED, 1f, false);
        String pl = pageLabel();
        int right = x0 + ROW_W;
        txt(g, pl, right - 16 - this.textRenderer.getWidth(pl), y0 - 30, col(MUTED, e));
        button(g, prevBtn, "<", e, MUTED, 1f, false);
        button(g, nextBtn, ">", e, MUTED, 1f, false);

        for (int i = 0; i < ROWS; i++) {
            int slot = slotOf(i);
            float f = MathHelper.clamp(e * 1.7f - i * 0.14f, 0f, 1f);
            int ry = y0 + i * (ROW_H + GAP);
            boolean empty = KitStore.isEmpty(slot);
            boolean hover = mx >= x0 && mx < x0 + ROW_W && my >= ry && my < ry + ROW_H;

            g.fill(x0, ry, x0 + ROW_W, ry + ROW_H, col(0xFFFFFF, (hover ? 0.09f : 0.04f) * f));
            g.fill(x0, ry, x0 + 2, ry + ROW_H, col(ACCENT, (hover ? 1f : empty ? 0.15f : 0.55f) * f));

            int ty = ry + 9;
            txt(g, String.format("%02d", slot + 1), x0 + 10, ty, col(MUTED, f));
            String name = empty ? "EMPTY" : fitName(KitStore.name(slot), 98);
            txt(g, name, x0 + 30, ty, col(empty ? MUTED : WHITE, f));

            if (!empty && f > 0.6f) {
                List<ItemStack> pv = preview(slot);
                int n = Math.min(MAX_ICONS, pv.size());
                for (int k = 0; k < n; k++) {
                    g.drawItem(pv.get(k), x0 + 132 + k * 18, ry + 5);
                }
                if (pv.size() > n) {
                    txt(g, "+" + (pv.size() - n), x0 + 132 + n * 18 + 2, ty, col(MUTED, f));
                }
            }

            button(g, storeBtn[i], isArmed("store", slot) ? "SURE?" : "STORE", f, WHITE, 0.85f, isArmed("store", slot));
            button(g, loadBtn[i], "LOAD", f);
            button(g, clearBtn[i], "×", f, WHITE, 0.85f, isArmed("clear", slot));
        }
    }

    // ---- VIEW ----------------------------------------------------------------------------------

    private void drawNamePanel(DrawContext g, float e) {
        g.fill(x0, y0, x0 + ROW_W, y0 + ROW_H, col(0xFFFFFF, 0.04f * e));
        boolean focused = nameField.isFocused();
        g.fill(x0, y0, x0 + 2, y0 + ROW_H, col(ACCENT, (focused ? 1f : 0.55f) * e));
        txt(g, "NAME", x0 + 10, y0 + 9, col(MUTED, e));
        int ux1 = x0 + 50;
        int ux2 = x0 + ROW_W - 46 - 6;
        g.fill(ux1, y0 + 21, ux2, y0 + 22, col(ACCENT, (focused ? 0.8f : 0.25f) * e));
        String cnt = nameField.getText().length() + "/" + KitStore.MAX_NAME;
        txt(g, cnt, x0 + ROW_W - 10 - this.textRenderer.getWidth(cnt), y0 + 9, col(MUTED, 0.8f * e));
    }

    /** Inventory slot id, short label and ghost letter for a grid cell. */
    private static String slotLabel(int idx) {
        if (idx == 39) return "HEAD";
        if (idx == 38) return "CHEST";
        if (idx == 37) return "LEGS";
        if (idx == 36) return "FEET";
        if (idx == 40) return "OFFHAND";
        if (idx < 9) return "HOTBAR " + (idx + 1);
        return "SLOT " + (idx - 8);
    }

    private void drawView(DrawContext g, int mx, int my, float e) {
        int slot = viewSlot;
        if (slot < 0 || KitStore.isEmpty(slot)) return;
        List<ItemStack> k = kit(slot);

        int gx = x0;
        int gy = y0 + 34;

        // grid layout: {inventory index, col, row-y offset}
        int[][] cells = new int[KitStore.ITEMS][3];
        int n = 0;
        int[] armor = {39, 38, 37, 36};
        for (int c = 0; c < 4; c++) cells[n++] = new int[]{armor[c], c, 0};
        cells[n++] = new int[]{40, 8, 0};
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) cells[n++] = new int[]{9 + r * 9 + c, c, 22 + r * 18};
        }
        for (int c = 0; c < 9; c++) cells[n++] = new int[]{c, c, 22 + 54 + 4};

        String[] ghost = new String[KitStore.ITEMS];
        ghost[39] = "H";
        ghost[38] = "C";
        ghost[37] = "L";
        ghost[36] = "F";
        ghost[40] = "O";

        ItemStack hoverStack = null;
        int hoverIdx = -1;
        for (int[] cell : cells) {
            int idx = cell[0];
            int cx = gx + cell[1] * 18;
            int cy = gy + cell[2];
            ItemStack s = idx < k.size() ? k.get(idx) : ItemStack.EMPTY;
            boolean hov = mx >= cx && mx < cx + 17 && my >= cy && my < cy + 17;
            if (hov) {
                hoverIdx = idx;
                hoverStack = s;
            }
            g.fill(cx, cy, cx + 17, cy + 17, col(0xFFFFFF, (hov ? 0.11f : 0.05f) * e));
            if (hov) g.fill(cx, cy + 16, cx + 17, cy + 17, col(ACCENT, e));
            if (s.isEmpty()) {
                if (ghost[idx] != null) ctxt(g, ghost[idx], cx + 9, cy + 5, col(MUTED, 0.35f * e));
            } else {
                g.drawItem(s, cx + 1, cy + 1);
                if (s.getCount() > 1) {
                    String c = String.valueOf(s.getCount());
                    g.drawText(this.textRenderer, c, cx + 17 - this.textRenderer.getWidth(c), cy + 9, col(WHITE, e), true);
                }
            }
        }

        // info line under the grid
        String info;
        int infoColor;
        if (hoverIdx >= 0 && !hoverStack.isEmpty()) {
            String nm = hoverStack.getName().getString().toUpperCase();
            if (hoverStack.getCount() > 1) nm += "  x" + hoverStack.getCount();
            info = slotLabel(hoverIdx) + "  -  " + nm;
            infoColor = col(ACCENT, e);
        } else if (hoverIdx >= 0) {
            info = slotLabel(hoverIdx) + "  -  EMPTY";
            infoColor = col(MUTED, e);
        } else {
            info = "HOVER A SLOT TO INSPECT IT";
            infoColor = col(MUTED, 0.8f * e);
        }
        txt(g, info, gx, gy + 98 + 6, infoColor);

        // right column: meta + actions
        int rx = x0 + 178;
        int items = itemCount(slot);
        txt(g, String.format("KIT %02d  -  %d ITEM%s", slot + 1, items, items == 1 ? "" : "S"), rx, gy + 2, col(MUTED, e));

        panelButton(g, viewBtn[V_LOAD], "LOAD", e, false);
        boolean sArm = isArmed("store", slot);
        panelButton(g, viewBtn[V_STORE], sArm ? "SURE?" : "OVERWRITE", e, sArm);
        panelButton(g, viewBtn[V_COPY], "COPY CODE", e, false);
        panelButton(g, viewBtn[V_DUPE], "DUPLICATE", e, false);
        boolean dArm = isArmed("clear", slot);
        panelButton(g, viewBtn[V_DELETE], dArm ? "SURE?" : "DELETE", e, dArm);
        panelButton(g, viewBtn[V_BACK], "BACK", e, false);
    }
}
