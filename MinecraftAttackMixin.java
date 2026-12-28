package com.imperial.client.mixin;

import com.imperial.client.modules.AutoSpear;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets AutoSpear swap to the spear right before a left click is processed. require=0 so a mismatch can't crash the game. */
@Mixin(Minecraft.class)
public abstract class MinecraftAttackMixin {
    @Inject(method = "startAttack", at = @At("HEAD"), require = 0)
    private void imperial$beforeAttack(CallbackInfoReturnable<Boolean> cir) {
        AutoSpear.beforeAttack((Minecraft) (Object) this);
    }
}
