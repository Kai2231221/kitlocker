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
 */
public final class KitApplier {
	public static final int SLOTS = 41; // 0-35 main, 36-39 armor (feet..head), 40 offhand

	private KitApplier() {
	}

	public static void apply(ServerPlayerEntity player, List<ItemStack> kit) {
		PlayerInventory inv = player.getInventory();
		int n = Math.min(SLOTS, inv.size());

		if (player.isCreative()) {
			for (int i = 0; i < n; i++) {
				inv.setStack(i, i < kit.size() ? kit.get(i).copy() : ItemStack.EMPTY);
			}
			finish(player, inv, Text.literal("Kit loaded"));
			return;
		}

		List<ItemStack> pool = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			ItemStack s = inv.getStack(i);
			if (!s.isEmpty()) {
				pool.add(s.copy());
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
			wanted += kit.get(i).getCount();
		}

		// pass 0: exact match (same item + same enchants/components), pass 1: same item only
		for (int pass = 0; pass < 2; pass++) {
			for (int i = 0; i < limit; i++) {
				ItemStack want = kit.get(i);
				if (want.isEmpty()) {
					continue;
				}
				int need = want.getCount() - result[i].getCount();
				for (ItemStack p : pool) {
					if (need <= 0) {
						break;
					}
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

		// everything the kit didn't ask for goes into free main slots, or is dropped
		for (ItemStack p : pool) {
			if (p.isEmpty()) {
				continue;
			}
			boolean placed = false;
			for (int j = 0; j < Math.min(36, n); j++) {
				if (result[j].isEmpty()) {
					result[j] = p.copy();
					placed = true;
					break;
				}
			}
			if (!placed) {
				player.dropItem(p.copy(), false);
			}
		}

		for (int i = 0; i < n; i++) {
			inv.setStack(i, result[i]);
		}

		int missing = wanted - found;
		finish(player, inv, missing <= 0
				? Text.literal("Kit loaded")
				: Text.literal("Kit loaded - " + missing + " item(s) missing from your inventory"));
	}

	private static void finish(ServerPlayerEntity player, PlayerInventory inv, Text message) {
		inv.markDirty();
		player.playerScreenHandler.sendContentUpdates();
		player.sendMessage(message, true);
	}
}
