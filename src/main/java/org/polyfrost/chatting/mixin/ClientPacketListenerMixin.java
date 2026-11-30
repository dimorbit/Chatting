package org.polyfrost.chatting.mixin;

//? if > 1.8.9 {
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.polyfrost.chatting.chat.ChatMentions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {
    @Inject(method = "sendChat", at = @At("HEAD"))
    private void chatting$recordOutgoingChat(String message, CallbackInfo ci) {
        ChatMentions.recordOutgoing(message);
    }

    @Inject(method = "sendCommand", at = @At("HEAD"))
    private void chatting$recordOutgoingCommand(String command, CallbackInfo ci) {
        if (command != null && !command.isEmpty()) {
            ChatMentions.recordOutgoing("/" + command);
        }
    }
}
//?}
