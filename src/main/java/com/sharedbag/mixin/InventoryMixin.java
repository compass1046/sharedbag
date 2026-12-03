package com.sharedbag.mixin;

import com.sharedbag.SharedBagConfig;
import com.sharedbag.SharedBagState;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 把服务端玩家的 Inventory 主背包（36 格）、护甲（4 格）、副手（1 格）全部挂接到全局共享列表，
 * 并把快捷栏选中槽同步到共享值。客户端的 Inventory 完全不改动，界面靠原版容器同步包刷新。
 */
@Mixin(Inventory.class)
public abstract class InventoryMixin {
    @Shadow
    @Final
    @Mutable
    public NonNullList<ItemStack> items;

    @Shadow
    @Final
    @Mutable
    public NonNullList<ItemStack> armor;

    @Shadow
    @Final
    @Mutable
    public NonNullList<ItemStack> offhand;

    @Shadow
    @Final
    @Mutable
    private List<NonNullList<ItemStack>> compartments;

    @Shadow
    @Final
    public Player player;

    @Shadow
    public int selected;

    /**
     * 构造器返回时（此时 player 字段已赋值）把三个列表换成共享列表，并重建 compartments，
     * 保证 getItem/setItem/removeItem/dropAll 等按槽位换算的逻辑看到的是同一份数据。
     */
    @Inject(method = "<init>", at = @At("RETURN"))
    private void sharedbag$shareOnCreate(Player owner, CallbackInfo ci) {
        if (!SharedBagConfig.enabled) {
            return;
        }
        if (owner.level() == null || owner.level().isClientSide()) {
            return;
        }
        if (owner instanceof FakePlayer) {
            // 自动化/机器类模组造出来的假玩家不接入共享背包：它们可能往里塞工具或清空背包。
            return;
        }
        SharedBagState.ensureInstalled(owner.getServer());
        if (!SharedBagState.isReady()) {
            // 共享数据没能载入（例如存档损坏已退回原版行为），这个 Inventory 就保持各自的背包。
            return;
        }
        NonNullList<ItemStack> shared = SharedBagState.items();
        if (this.items == shared) {
            return;
        }
        this.items = shared;
        this.armor = SharedBagState.armor();
        this.offhand = SharedBagState.offhand();
        this.compartments = List.of(this.items, this.armor, this.offhand);
        this.selected = SharedBagState.selected();
    }

    /**
     * 原版 load() 会先清空 items/armor/offhand 再填充玩家自己的 NBT 副本——对共享背包来说这是灾难
     * （会把所有人的背包清空并换成这个玩家的旧副本），所以整段取消；数据由 SharedBagData 负责。
     * 例外：第一次开启开关时共享背包还是空的，这时放行一次，让第一个登录玩家的存档背包直接读进共享列表，
     * 相当于用他的背包做初始化。
     */
    @Inject(method = "load", at = @At("HEAD"), cancellable = true)
    private void sharedbag$skipLoad(ListTag tag, CallbackInfo ci) {
        if (!SharedBagState.isShared(this.items)) {
            return;
        }
        if (SharedBagState.consumeSeedPermission(tag, this.player.getScoreboardName())) {
            return;
        }
        // 开启前留在自己存档里的东西不能就这么抹掉：并入共享背包（每个玩家只并入一次）。
        SharedBagState.absorbLegacyInventory(tag, this.player);
        ci.cancel();
    }

    /**
     * 原版 save() 会把背包写进每个玩家自己的玩家数据。共享背包时会写出一份副本，
     * 万一之后关掉总开关，每个人都会从自己那份副本里读回一整套物品（刷物品）。
     * 所以共享状态下一律不写，数据只由 SharedBagData 负责。
     */
    @Inject(method = "save", at = @At("RETURN"), cancellable = true)
    private void sharedbag$skipSave(ListTag tag, CallbackInfoReturnable<ListTag> cir) {
        if (SharedBagState.isShared(this.items)) {
            // 返回空列表而不是取消（取消会让方法返回 null，调用方 tag.put 会炸）。
            cir.setReturnValue(new ListTag());
        }
    }

    /**
     * 死亡掉落。默认（protect_on_death=false）保持原版行为：共享背包里的东西全部掉在死亡地点并清空。
     * 把 protect_on_death 改成 true 则一人死亡不掉落任何东西。
     */
    @Inject(method = "dropAll", at = @At("HEAD"), cancellable = true)
    private void sharedbag$dropAll(CallbackInfo ci) {
        if (!SharedBagConfig.protectOnDeath || !SharedBagState.isShared(this.items)) {
            return;
        }
        ci.cancel();
    }
}