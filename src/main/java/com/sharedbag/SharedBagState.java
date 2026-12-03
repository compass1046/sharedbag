package com.sharedbag;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;

/**
 * 全局共享状态：主背包 36 格、护甲 4 格、副手 1 格、末影箱 27 格、快捷栏选中槽全部只有一份，
 * 所有服务端玩家的 Inventory / enderChestInventory 都指向这里。全维度共用同一份（不分维度）。
 */
public final class SharedBagState {
    public static final int ITEM_SLOTS = 36;
    public static final int ARMOR_SLOTS = 4;
    public static final int OFFHAND_SLOTS = 1;

    private static SharedBagData data;

    private static NonNullList<ItemStack> sharedItems = NonNullList.withSize(ITEM_SLOTS, ItemStack.EMPTY);
    private static NonNullList<ItemStack> sharedArmor = NonNullList.withSize(ARMOR_SLOTS, ItemStack.EMPTY);
    private static NonNullList<ItemStack> sharedOffhand = NonNullList.withSize(OFFHAND_SLOTS, ItemStack.EMPTY);
    private static PlayerEnderChestContainer sharedEnder = new PlayerEnderChestContainer();
    private static int sharedSelected;

    /** 每个在线玩家上一次的选中槽，用来识别"是谁改了选中槽"。 */
    private static final Map<ServerPlayer, Integer> lastKnownSelected = new IdentityHashMap<>();

    private SharedBagState() {
    }

    public static NonNullList<ItemStack> items() {
        return sharedItems;
    }

    public static NonNullList<ItemStack> armor() {
        return sharedArmor;
    }

    public static NonNullList<ItemStack> offhand() {
        return sharedOffhand;
    }

    public static PlayerEnderChestContainer ender() {
        return sharedEnder;
    }

    public static int selected() {
        return sharedSelected;
    }

    /** 传入的列表是否就是共享列表（用来判断某个 Inventory 是否已经挂接）。 */
    public static boolean isShared(NonNullList<ItemStack> list) {
        return list == sharedItems || list == sharedArmor || list == sharedOffhand;
    }

    public static boolean isSharedEnder(PlayerEnderChestContainer container) {
        return container == sharedEnder;
    }

    public static boolean isReady() {
        return data != null;
    }

    private static boolean isEmptyAll() {
        return isAllEmpty(sharedItems) && isAllEmpty(sharedArmor) && isAllEmpty(sharedOffhand);
    }

    private static boolean isAllEmpty(NonNullList<ItemStack> list) {
        for (ItemStack stack : list) {
            if (!stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 第一次开启开关、且共享背包还是空的时候，放行一次原版 load，让第一个登录玩家的存档背包直接读进共享列表，
     * 当作共享背包的初始内容（否则开启瞬间所有人都会变成空手）。之后所有人都不再读自己的玩家数据。
     */
    public static synchronized boolean consumeSeedPermission(ListTag tag, String playerName) {
        if (data == null || data.seeded) {
            return false;
        }
        if (tag == null || tag.isEmpty()) {
            // 空存档不占名额，留给后面真正有物品的玩家。
            return false;
        }
        data.seeded = true;
        data.setDirty();
        if (!isEmptyAll()) {
            return false;
        }
        SharedBagMod.LOGGER.info("[sharedbag] 共享背包为空，用玩家 {} 的存档背包作为初始内容", playerName);
        return true;
    }

    /**
     * 开启共享后，玩家存档里（开启前）还没转移的旧背包：并入共享背包，塞不下的直接掉在他脚下。
     * 这样在已经玩了一阵的存档里打开开关，也不会把别人的东西悄悄抹掉；每个玩家只并入一次。
     */
    public static synchronized void absorbLegacyInventory(ListTag tag, Player player) {
        if (data == null || tag == null || tag.isEmpty() || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (!data.absorbed.add(serverPlayer.getUUID())) {
            return;
        }
        data.setDirty();
        int groups = 0;
        int droppedGroups = 0;
        for (int i = 0; i < tag.size(); i++) {
            CompoundTag entry = tag.getCompound(i);
            if (!entry.contains("id")) {
                continue;
            }
            ItemStack stack = ItemStack.parse(serverPlayer.registryAccess(), entry).orElse(ItemStack.EMPTY);
            if (stack.isEmpty()) {
                continue;
            }
            serverPlayer.getInventory().add(stack);
            if (!stack.isEmpty()) {
                serverPlayer.drop(stack, false, false);
                droppedGroups++;
            }
            groups++;
        }
        if (groups > 0) {
            SharedBagMod.LOGGER.info("[sharedbag] 把玩家 {} 开启前的旧背包并入共享背包：{} 组（其中 {} 组放不下已掉在他脚下）",
                    serverPlayer.getScoreboardName(), groups, droppedGroups);
        }
    }

    /** 服务器启动时从存档读入共享背包。总开关关闭时什么都不做（保持原版行为）。 */
    public static synchronized void install(MinecraftServer server) {
        if (server == null) {
            return;
        }
        if (!SharedBagConfig.enabled) {
            SharedBagMod.LOGGER.info("[sharedbag] 总开关未开启，共享背包不介入（config/sharedbag.properties 里 enabled=true 或 /compass on 后重进世界生效）");
            return;
        }
        SharedBagData loaded;
        try {
            loaded = SharedBagData.get(server);
        } catch (RuntimeException e) {
            // 存档里的 sharedbag_inventory.dat 损坏/版本不对时不能让玩家陷入“半共享”状态：
            // 直接退回原版行为（各人独立背包），把错误写进日志让服主知道。
            data = null;
            SharedBagConfig.enabled = false;
            SharedBagMod.LOGGER.error("[sharedbag] 读取共享背包存档失败，本次已退回原版行为（各人独立背包）", e);
            return;
        }
        sharedItems = loaded.items;
        sharedArmor = loaded.armor;
        sharedOffhand = loaded.offhand;
        sharedEnder = loaded.ender;
        sharedSelected = Math.max(0, Math.min(8, loaded.selected));
        lastKnownSelected.clear();
        data = loaded;
        SharedBagMod.LOGGER.info("[sharedbag] 已载入共享背包数据（物品 {} / 护甲 {} / 副手 {} 格，末影箱 {} 格，选中槽 {}）",
                sharedItems.size(), sharedArmor.size(), sharedOffhand.size(), sharedEnder.getContainerSize(), sharedSelected);
    }

    /** 兜底：万一玩家比 ServerStartedEvent 更早被创建。 */
    public static void ensureInstalled(MinecraftServer server) {
        if (!SharedBagConfig.enabled || data != null) {
            return;
        }
        install(server);
    }

    /**
     * 服务器关闭/换存档时断开共享数据（避免下一个世界串用上一份）。
     * 故意<b>不</b>换掉列表实例：存档/停服过程中可能还有玩家的 Inventory 指着这些列表，
     * 一旦换成新实例，isShared() 就认不出来了，会把共享内容当成个人背包写进玩家数据（等于复制物品）。
     */
    public static synchronized void reset() {
        data = null;
        lastKnownSelected.clear();
    }

    public static void markDirty() {
        if (data != null) {
            data.setDirty();
        }
    }

    /**
     * 每 tick 同步快捷栏选中槽：
     * <ul>
     *   <li>某个玩家的选中槽和他上次被记录的值不同 → 是他在操作，把他选的值作为新的共享值同步给其他人；</li>
     *   <li>否则如果他的选中槽和共享值不同（比如刚登录/刚重生）→ 强制改成共享值并补发握持槽包。</li>
     * </ul>
     */
    public static void tickSelection(MinecraftServer server) {
        if (!SharedBagConfig.enabled || data == null) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            lastKnownSelected.clear();
            return;
        }

        for (ServerPlayer player : players) {
            Inventory inventory = player.getInventory();
            Integer last = lastKnownSelected.get(player);
            int current = inventory.selected;
            if (current < 0 || current > 8) {
                // 存档被改坏时兜底，避免把非法槽位发给客户端。
                current = 0;
                inventory.selected = 0;
            }

            if (last == null) {
                // 新登录/新重生的玩家：以共享值为准。
                if (current != sharedSelected) {
                    inventory.selected = sharedSelected;
                    pushSelected(player, sharedSelected);
                }
                lastKnownSelected.put(player, sharedSelected);
            } else if (last != current) {
                // 这名玩家自己改了选中槽，采用他的值并广播给其他人。
                sharedSelected = current;
                lastKnownSelected.put(player, current);
                for (ServerPlayer other : players) {
                    if (other == player) {
                        continue;
                    }
                    if (other.getInventory().selected != current) {
                        other.getInventory().selected = current;
                        lastKnownSelected.put(other, current);
                        pushSelected(other, current);
                    }
                }
                break;
            } else if (current != sharedSelected) {
                inventory.selected = sharedSelected;
                lastKnownSelected.put(player, sharedSelected);
                pushSelected(player, sharedSelected);
            }
        }

        if (lastKnownSelected.size() > players.size()) {
            lastKnownSelected.keySet().retainAll(new HashSet<>(players));
        }
    }

    private static void pushSelected(ServerPlayer player, int slot) {
        if (player.connection == null) {
            return;
        }
        player.connection.send(new ClientboundSetCarriedItemPacket(slot));
    }
}