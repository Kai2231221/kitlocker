package com.kitlocker;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;

/**
 * Minimal, cinematic kit screen: letterbox bars, a slow fade-in, thin type, one accent colour.
 * The real (vanilla) buttons are invisible (alpha 0) and only provide clicking + hover state;
 * everything you see is drawn in render().
 */
public class KitScreen extends Screen {
	private static final int ROW_W = 340;
	private static final int ROW_H = 26;
	private static final int GAP = 5;
	private static final int BTN_W = 46;
	private static final int MAX_ICONS = 6;

	private static final int WHITE = 0xEDE6D6;
	private static final int MUTED = 0x8A8478;
	private static final int ACCENT = 0xD8B06A;

	private final List<List<ItemStack>> cache = new ArrayList<>();
	private final ButtonWidget[] storeBtn = new ButtonWidget[KitStore.SLOTS];
	private final ButtonWidget[] loadBtn = new ButtonWidget[KitStore.SLOTS];
	private final ButtonWidget[] clearBtn = new ButtonWidget[KitStore.SLOTS];

	private long openedAt;
	private int x0;
	private int y0;
	private String status = "";
	private long statusAt;

	public KitScreen() {
		super(Text.translatable("screen.kitlocker.title"));
	}

	@Override
	protected void init() {
		openedAt = Util.getMeasuringTimeMs();

		int totalH = KitStore.SLOTS * (ROW_H + GAP) - GAP;
		int bar = (int) (height * 0.12f);
		x0 = (width - ROW_W) / 2;
		y0 = Math.max(bar + 38, (height - totalH) / 2 + 8);

		for (int i = 0; i < KitStore.SLOTS; i++) {
			final int slot = i;
			int y = y0 + i * (ROW_H + GAP);
			int right = x0 + ROW_W;
			clearBtn[i] = invisible(right - 16, y, 16, ROW_H, () -> onClear(slot));
			loadBtn[i] = invisible(right - 16 - BTN_W - 4, y, BTN_W, ROW_H, () -> onLoad(slot));
			storeBtn[i] = invisible(right - 16 - (BTN_W + 4) * 2, y, BTN_W, ROW_H, () -> onStore(slot));
		}
		refresh();
	}

	private ButtonWidget invisible(int x, int y, int w, int h, Runnable action) {
		ButtonWidget b = ButtonWidget.builder(Text.empty(), button -> action.run())
				.dimensions(x, y, w, h)
				.build();
		b.setAlpha(0f);
		addDrawableChild(b);
		return b;
	}

	private void refresh() {
		cache.clear();
		for (int i = 0; i < KitStore.SLOTS; i++) {
			boolean empty = KitStore.isEmpty(i);
			cache.add(empty ? List.of() : KitStore.read(i, client.world.getRegistryManager()));
			loadBtn[i].active = !empty;
			clearBtn[i].active = !empty;
		}
	}

	private void say(String text) {
		status = text;
		statusAt = Util.getMeasuringTimeMs();
	}

	private void onStore(int slot) {
		PlayerInventory inv = client.player.getInventory();
		List<ItemStack> list = new ArrayList<>();
		boolean any = false;
		for (int j = 0; j < KitApplier.SLOTS; j++) {
			ItemStack s = j < inv.size() ? inv.getStack(j).copy() : ItemStack.EMPTY;
			if (!s.isEmpty()) {
				any = true;
			}
			list.add(s);
		}
		if (!any) {
			say("Nothing to store - your inventory is empty");
			return;
		}
		KitStore.save(slot, "Kit " + (slot + 1), list, client.world.getRegistryManager());
		refresh();
		say("Kit " + (slot + 1) + " stored");
	}

	private void onLoad(int slot) {
		if (!ClientPlayNetworking.canSend(LoadKitPayload.ID)) {
			say("This server doesn't have Kit Locker installed");
			return;
		}
		ClientPlayNetworking.send(new LoadKitPayload(new ArrayList<>(cache.get(slot))));
		close();
	}

	private void onClear(int slot) {
		KitStore.clear(slot);
		refresh();
		say("Kit " + (slot + 1) + " cleared");
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	// no vanilla blur / dirt background: we draw our own dim in render()
	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
	}

	private static int col(int rgb, float alpha) {
		int a = MathHelper.clamp((int) (alpha * 255f), 0, 255);
		return (a << 24) | (rgb & 0xFFFFFF);
	}

	private void txt(DrawContext ctx, String s, int x, int y, int color) {
		if ((color >>> 24) < 8) {
			return; // vanilla treats near-zero alpha as opaque, so skip instead
		}
		ctx.drawText(textRenderer, s, x, y, color, false);
	}

	private void ctxt(DrawContext ctx, String s, int cx, int y, int color) {
		txt(ctx, s, cx - textRenderer.getWidth(s) / 2, y, color);
	}

	private static String spaced(String s) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < s.length(); i++) {
			sb.append(s.charAt(i));
			if (i < s.length() - 1) {
				sb.append(' ');
			}
		}
		return sb.toString();
	}

	private List<ItemStack> preview(int slot) {
		List<ItemStack> kit = cache.get(slot);
		List<ItemStack> out = new ArrayList<>();
		if (kit.isEmpty()) {
			return out;
		}
		int[] order = new int[KitApplier.SLOTS];
		int k = 0;
		for (int j = 39; j >= 36; j--) { // head -> feet
			order[k++] = j;
		}
		order[k++] = 40; // offhand
		for (int j = 0; j < 36; j++) {
			order[k++] = j;
		}
		for (int idx : order) {
			if (idx < kit.size() && !kit.get(idx).isEmpty()) {
				out.add(kit.get(idx));
			}
		}
		return out;
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		float t = MathHelper.clamp((Util.getMeasuringTimeMs() - openedAt) / 700f, 0f, 1f);
		float e = 1f - (1f - t) * (1f - t) * (1f - t);

		// dim + letterbox
		ctx.fill(0, 0, width, height, col(0x000000, 0.74f * e));
		int bar = (int) (height * 0.12f * e);
		ctx.fill(0, 0, width, bar, 0xFF000000);
		ctx.fill(0, height - bar, width, height, 0xFF000000);
		ctx.fill(0, bar, width, bar + 1, col(ACCENT, 0.35f * e));
		ctx.fill(0, height - bar - 1, width, height - bar, col(ACCENT, 0.35f * e));

		super.render(ctx, mouseX, mouseY, delta); // invisible buttons

		// title
		ctxt(ctx, spaced("KIT LOCKER"), width / 2, y0 - 30, col(WHITE, e));
		int lineW = 24;
		ctx.fill(width / 2 - lineW, y0 - 17, width / 2 + lineW, y0 - 16, col(ACCENT, e));

		// rows
		for (int i = 0; i < KitStore.SLOTS; i++) {
			float a = MathHelper.clamp(e * 1.7f - i * 0.14f, 0f, 1f);
			int y = y0 + i * (ROW_H + GAP);
			boolean empty = KitStore.isEmpty(i);
			boolean rowHover = mouseX >= x0 && mouseX < x0 + ROW_W && mouseY >= y && mouseY < y + ROW_H;

			ctx.fill(x0, y, x0 + ROW_W, y + ROW_H, col(0xFFFFFF, (rowHover ? 0.09f : 0.04f) * a));
			ctx.fill(x0, y, x0 + 2, y + ROW_H, col(ACCENT, (rowHover ? 1f : empty ? 0.15f : 0.55f) * a));

			int ty = y + (ROW_H - 8) / 2;
			txt(ctx, String.format("%02d", i + 1), x0 + 10, ty, col(MUTED, a));
			txt(ctx, empty ? "EMPTY" : spaced(KitStore.name(i).toUpperCase()).replace("K I T", "KIT"), x0 + 30, ty,
					col(empty ? MUTED : WHITE, a));

			if (!empty && a > 0.6f) {
				List<ItemStack> items = preview(i);
				int shown = Math.min(MAX_ICONS, items.size());
				for (int n = 0; n < shown; n++) {
					ctx.drawItem(items.get(n), x0 + 96 + n * 18, y + (ROW_H - 16) / 2);
				}
				if (items.size() > shown) {
					txt(ctx, "+" + (items.size() - shown), x0 + 96 + shown * 18 + 2, ty, col(MUTED, a));
				}
			}

			button(ctx, storeBtn[i], "STORE", a);
			button(ctx, loadBtn[i], "LOAD", a);
			button(ctx, clearBtn[i], "×", a);
		}

		// footer
		boolean creative = client != null && client.player != null && client.player.isCreative();
		String hint = creative
				? "CREATIVE  -  LOAD SPAWNS THE KIT EXACTLY"
				: "LOAD REARRANGES THE ITEMS YOU ALREADY CARRY";
		ctxt(ctx, hint, width / 2, height - bar - 26, col(MUTED, 0.8f * e));
		long since = Util.getMeasuringTimeMs() - statusAt;
		if (!status.isEmpty() && since < 2500) {
			float fade = since > 1800 ? 1f - (since - 1800) / 700f : 1f;
			ctxt(ctx, status, width / 2, height - bar - 14, col(ACCENT, fade));
		}
		ctxt(ctx, "ESC TO CLOSE", width / 2, height - bar + Math.max(4, bar / 2 - 4), col(MUTED, 0.6f * e));
	}

	private void button(DrawContext ctx, ButtonWidget b, String label, float a) {
		boolean hover = b.isHovered() && b.active;
		int color = !b.active ? col(MUTED, 0.35f * a) : hover ? col(ACCENT, a) : col(WHITE, 0.85f * a);
		int cx = b.getX() + b.getWidth() / 2;
		int ty = b.getY() + (b.getHeight() - 8) / 2;
		ctxt(ctx, label, cx, ty, color);
		if (hover) {
			int w = textRenderer.getWidth(label);
			ctx.fill(cx - w / 2, ty + 10, cx + w / 2, ty + 11, col(ACCENT, a));
		}
	}
}
