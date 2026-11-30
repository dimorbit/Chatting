package org.polyfrost.chatting.mixin;

//? if = 1.8.9 {
/*import net.minecraft.client.gui.screens.Screen;
import org.polyfrost.chatting.chat.ChatMentions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Screen.class)
public class ScreenMixin {
    @Inject(method = "sendChatMessage(Ljava/lang/String;Z)V", at = @At("HEAD"))
    private void chatting$recordOutgoing(String message, boolean addToChat, CallbackInfo ci) {
        ChatMentions.onOutgoing(message);
    }
}
*///?}
