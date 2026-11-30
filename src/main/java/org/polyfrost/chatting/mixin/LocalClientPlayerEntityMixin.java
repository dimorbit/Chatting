package org.polyfrost.chatting.mixin;

//? if = 1.8.9 {
/*import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import org.polyfrost.chatting.chat.ChatMentions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalClientPlayerEntity.class)
public class LocalClientPlayerEntityMixin {
    @Inject(method = "sendChat", at = @At("HEAD"))
    private void chatting$recordOutgoingChat(String message, CallbackInfo ci) {
        ChatMentions.recordOutgoing(message);
    }
}
*///?}
