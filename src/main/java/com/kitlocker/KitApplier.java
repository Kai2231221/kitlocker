package com.kitlocker;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/**
 * Server-side kit loading.
 *
 * Creative: the kit is applied exactly as stored.
 * Anything else: the kit never creates items. It rearranges what the player already carries
 * into the stored layout, and tells them what was missing.
 *
 * Modes: ALL (whole inventory), HOTBAR (slots 0-8 only), ARMOR (slots 36-39 only).
 * Slots outside the mode are left alone, except that items can be pulled out of them to fill the kit.
 */
public final class KitApplier {
	public static final int SLOTS = 41; // 0-35 main, 36-39 armor (feet..head), 40 offhand

	public static final int MODE_ALL = 0;
	public static final int MODE_HOTBAR = 1;
	public static final int MODE_ARMOR = 2;

	private KitApplier() {
	}

	private static boolean inMask(int mode, int slot) {
		return switch (mode) {
			case MODE_HOTBAR -> slot >= 0 && slot < 9;
			case MODE_ARMOR -> slot >= 36 && slot <= 39;
			default -> true;
		};
	}

	private static final class Entry {
		final int slot;
		final ItemStack stack;

		Entry(int slot, ItemStack stack) {
			this.slot = slot;
			this.stack = stack;
		}
	}

	public static void apply(ServerPlayerEntity player, List<ItemStack> kit, int mode) {
		if (mode < MODE_ALL || mode > MODE_ARMOR) {
			mode = MODE_ALL;
		}
		PlayerInventory inv = player.getInventory();
		int n = Math.min(SLOTS, inv.size());
		String label = mode == MODE_HOTBAR ? "Hotbar" : mode == MODE_ARMOR ? "Armor" : "Kit";

		if (player.isCreative()) {
			for (int i = 0; i < n; i++) {
				if (inMask(mode, i)) {
					inv.setStack(i, i < kit.size() ? kit.get(i).copy() : ItemStack.EMPTY);
				}
			}
			finish(player, inv, label + " loaded");
			return;
		}

		List<Entry> pool = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			ItemStack s = inv.getStack(i);
			if (!s.isEmpty()) {
				pool.add(new Entry(i, s.copy()));
			}
		}

		ItemStack[] result = new ItemStack[n];
		for (int i = 0; i < n; i++) {
			result[i] = ItemStack.EMPTY;
		}

		int wanted = 0;
		int found = 0;
		int limit = Math.min(n, kit.size());
		for (int i = 0; i < limit; i++) {
			if (inMask(mode, i)) {
				wanted += kit.get(i).getCount();
			}
		}

		// pass 0: exact match (same item + same enchants/components), pass 1: same item only
		for (int pass = 0; pass < 2; pass++) {
			for (int i = 0; i < limit; i++) {
				if (!inMask(mode, i)) {
					continue;
				}
				ItemStack want = kit.get(i);
				if (want.isEmpty()) {
					continue;
				}
				int need = want.getCount() - result[i].getCount();
				for (Entry e : pool) {
					if (need <= 0) {
						break;
					}
					ItemStack p = e.stack;
					if (p.isEmpty()) {
						continue;
					}
					boolean match = pass == 0
							? ItemStack.areItemsAndComponentsEqual(p, want)
							: ItemStack.areItemsEqual(p, want);
					if (!match) {
						continue;
					}
					if (!result[i].isEmpty() && !ItemStack.areItemsAndComponentsEqual(result[i], p)) {
						continue;
					}
					int take = Math.min(need, Math.min(p.getCount(), p.getMaxCount() - result[i].getCount()));
					if (take <= 0) {
						continue;
					}
					if (result[i].isEmpty()) {
						result[i] = p.copyWithCount(take);
					} else {
						result[i].increment(take);
					}
					p.decrement(take);
					need -= take;
					found += take;
				}
			}
		}

		// rebuild the inventory: slots outside the mode keep what is left of their stacks
		for (int i = 0; i < n; i++) {
			if (!inMask(mode, i)) {
				inv.setStack(i, ItemStack.EMPTY);
			}
		}
		List<ItemStack> leftover = new ArrayList<>();
		for (Entry e : pool) {
			if (e.stack.isEmpty()) {
				continue;
			}
			if (!inMask(mode, e.slot)) {
				inv.setStack(e.slot, e.stack);
			} else {
				leftover.add(e.stack);
			}
		}
		for (int i = 0; i < n; i++) {
			if (inMask(mode, i)) {
				inv.setStack(i, result[i]);
			}
		}

		// everything the kit didn't ask for: free main-inventory slots first, then the hotbar, else drop
		for (ItemStack p : leftover) {
			if (!placeInFreeSlot(inv, n, mode, p, false) && !placeInFreeSlot(inv, n, mode, p, true)) {
				player.dropItem(p.copy(), false);
			}
		}

		int missing = wanted - found;
		finish(player, inv, missing <= 0
				? label + " loaded"
				: label + " loaded - " + missing + " item(s) missing from your inventory");
	}

	/** Puts the stack in the first empty slot 9..35 then 0..8; the first pass skips slots inside the mode. */
	private static boolean placeInFreeSlot(PlayerInventory inv, int n, int mode, ItemStack p, boolean allowMasked) {
		int[] order = new int[36];
		int k = 0;
		for (int j = 9; j < 36; j++) {
			order[k++] = j;
		}
		for (int j = 0; j < 9; j++) {
			order[k++] = j;
		}
		for (int j : order) {
			if (j >= n) {
				continue;
			}
			if (!allowMasked && inMask(mode, j) && mode != MODE_ALL) {
				continue;
			}
			if (inv.getStack(j).isEmpty()) {
				inv.setStack(j, p.copy());
				return true;
			}
		}
		return false;
	}

	private static void finish(ServerPlayerEntity player, PlayerInventory inv, String message) {
		inv.markDirty();
		player.playerScreenHandler.sendContentUpdates();
		player.sendMessage(Text.literal(message), true);
	}
}
