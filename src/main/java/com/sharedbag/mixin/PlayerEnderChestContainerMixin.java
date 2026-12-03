package com.sharedbag.mixin;

import com.sharedbag.SharedBagState;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 共享末影箱的两个细节修正：
 * <ul>
 *   <li>玩家登录时原版会用他自己存档里的 EnderItems 覆盖末影箱（会清空共享内容），这里整段跳过；</li>
 *   <li>共享容器只有一个 activeChest 字段，两个人开不同末影箱时原版 stillValid 会误判，这里直接放行。</li>
 * </ul>
 */
@Mixin(PlayerEnderChestContainer.class)
public abstract class PlayerEnderChestContainerMixin {
    @Inject(method = "fromTag", at = @At("HEAD"), cancellable = true)
    private void sharedbag$skipLoad(ListTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        if (SharedBagState.isSharedEnder((PlayerEnderChestContainer) (Object) this)) {
            ci.cancel();
        }
    }

    @Inject(method = "stillValid", at = @At("HEAD"), cancellable = true)
    private void sharedbag$alwaysValid(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (SharedBagState.isSharedEnder((PlayerEnderChestContainer) (Object) this)) {
            cir.setReturnValue(true);
        }
    }

    /**
     * 共享末影箱不再往每个玩家的玩家数据里写一份副本（否则关掉总开关后会各自读回一份，等于刷物品）。
     * 末影箱内容由 SharedBagData 自己按槽位序列化，不经过这里。
     */
    @Inject(method = "createTag", at = @At("HEAD"), cancellable = true)
    private void sharedbag$skipSave(HolderLookup.Provider registries, CallbackInfoReturnable<ListTag> cir) {
        if (SharedBagState.isSharedEnder((PlayerEnderChestContainer) (Object) this)) {
            cir.setReturnValue(new ListTag());
        }
    }
}