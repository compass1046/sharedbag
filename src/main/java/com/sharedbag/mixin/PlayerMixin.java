package com.sharedbag.mixin;

import com.mojang.authlib.GameProfile;
import com.sharedbag.SharedBagConfig;
import com.sharedbag.SharedBagState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 把服务端玩家的末影箱容器换成全局共享实例（全维度、全队伍共用同一个 27 格末影箱）。
 */
@Mixin(Player.class)
public abstract class PlayerMixin {
    @Shadow
    protected PlayerEnderChestContainer enderChestInventory;

    @Inject(method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;FLcom/mojang/authlib/GameProfile;)V",
            at = @At("RETURN"))
    private void sharedbag$shareEnderChest(Level level, BlockPos pos, float yRot, GameProfile profile, CallbackInfo ci) {
        if (!SharedBagConfig.enabled) {
            return;
        }
        if (level == null || level.isClientSide()) {
            return;
        }
        Player self = (Player) (Object) this;
        if (self instanceof FakePlayer) {
            // 假玩家不接入共享末影箱。
            return;
        }
        MinecraftServer server = self.getServer();
        if (server == null) {
            return;
        }
        SharedBagState.ensureInstalled(server);
        if (!SharedBagState.isReady()) {
            return;
        }
        if (this.enderChestInventory != SharedBagState.ender()) {
            this.enderChestInventory = SharedBagState.ender();
        }
    }
}