package com.kitlocker;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Client -> server: "load this kit".
 * stacks: 41 slots (36 main, 4 armor, 1 offhand). mode: 0 = all, 1 = hotbar only, 2 = armor only.
 */
public record LoadKitPayload(List<ItemStack> stacks, int mode) implements CustomPayload {
	public static final CustomPayload.Id<LoadKitPayload> ID =
			new CustomPayload.Id<>(Identifier.of(KitLocker.MOD_ID, "load_kit"));

	public static final PacketCodec<RegistryByteBuf, LoadKitPayload> CODEC = PacketCodec.tuple(
			ItemStack.OPTIONAL_PACKET_CODEC.collect(PacketCodecs.toList(KitApplier.SLOTS)),
			LoadKitPayload::stacks,
			PacketCodecs.VAR_INT,
			LoadKitPayload::mode,
			LoadKitPayload::new);

	@Override
	public CustomPayload.Id<? extends CustomPayload> getId() {
		return ID;
	}
}
