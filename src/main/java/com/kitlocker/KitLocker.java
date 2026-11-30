package com.kitlocker;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

public class KitLocker implements ModInitializer {
	public static final String MOD_ID = "kitlocker";

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.playC2S().register(LoadKitPayload.ID, LoadKitPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(LoadKitPayload.ID,
				(payload, context) -> KitApplier.apply(context.player(), payload.stacks(), payload.mode()));
	}
}
