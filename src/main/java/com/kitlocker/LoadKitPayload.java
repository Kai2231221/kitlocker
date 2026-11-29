package com.kitlocker;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Client -> server: "load this kit" (41 slots: 36 main, 4 armor, 1 offhand). */
public record LoadKitPayload(List<ItemStack> stacks) implements CustomPayload {
	public static final CustomPayload.Id<LoadKitPayload> ID =
			new CustomPayload.Id<>(Identifier.of(KitLocker.MOD_ID, "load_kit"));

	public static final PacketCodec<RegistryByteBuf, LoadKitPayload> CODEC = PacketCodec.tuple(
			ItemStack.OPTIONAL_PACKET_CODEC.collect(PacketCodecs.toList(KitApplier.SLOTS)),
			LoadKitPayload::stacks,
			LoadKitPayload::new);

	@Override
	public CustomPayload.Id<? extends CustomPayload> getId() {
		return ID;
	}
}
