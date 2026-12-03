package com.sharedbag;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 存档持久化：共享的主背包/护甲/副手/末影箱/选中槽写进 <世界目录>/data/sharedbag_inventory.dat。
 */
public final class SharedBagData extends SavedData {
    public static final String ID = "sharedbag_inventory";

    public final NonNullList<ItemStack> items = NonNullList.withSize(SharedBagState.ITEM_SLOTS, ItemStack.EMPTY);
    public final NonNullList<ItemStack> armor = NonNullList.withSize(SharedBagState.ARMOR_SLOTS, ItemStack.EMPTY);
    public final NonNullList<ItemStack> offhand = NonNullList.withSize(SharedBagState.OFFHAND_SLOTS, ItemStack.EMPTY);
    public final PlayerEnderChestContainer ender = new PlayerEnderChestContainer();
    public int selected;
    /** 是否已经做过「用第一个登录玩家的背包初始化共享背包」这一步（避免反复拿别人存档覆盖）。 */
    public boolean seeded;
    /** 已经把自己开启前的旧背包并进共享背包的玩家（防止崩溃重登时重复并入）。 */
    public final Set<UUID> absorbed = new HashSet<>();

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("Items", saveList(this.items, registries));
        tag.put("Armor", saveList(this.armor, registries));
        tag.put("Offhand", saveList(this.offhand, registries));
        tag.put("Ender", saveContainer(this.ender, registries));
        tag.putInt("SelectedItemSlot", this.selected);
        tag.putBoolean("Seeded", this.seeded);
        ListTag absorbedTag = new ListTag();
        for (UUID id : this.absorbed) {
            absorbedTag.add(StringTag.valueOf(id.toString()));
        }
        tag.put("Absorbed", absorbedTag);
        return tag;
    }

    /** 末影箱不走 PlayerEnderChestContainer.createTag（共享容器上被 Mixin 停了），这里自己按槽位序列化。 */
    private static ListTag saveContainer(PlayerEnderChestContainer container, HolderLookup.Provider registries) {
        ListTag out = new ListTag();
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (!stack.isEmpty()) {
                CompoundTag entry = new CompoundTag();
                entry.putByte("Slot", (byte) i);
                out.add(stack.save(registries, entry));
            }
        }
        return out;
    }

    private static void readContainer(ListTag source, PlayerEnderChestContainer target, HolderLookup.Provider registries) {
        for (int i = 0; i < target.getContainerSize(); i++) {
            target.setItem(i, ItemStack.EMPTY);
        }
        for (int i = 0; i < source.size(); i++) {
            CompoundTag entry = source.getCompound(i);
            int slot = entry.getByte("Slot") & 255;
            if (slot >= 0 && slot < target.getContainerSize()) {
                target.setItem(slot, ItemStack.parse(registries, entry).orElse(ItemStack.EMPTY));
            }
        }
    }

    private static ListTag saveList(NonNullList<ItemStack> list, HolderLookup.Provider registries) {
        ListTag out = new ListTag();
        for (int i = 0; i < list.size(); i++) {
            ItemStack stack = list.get(i);
            if (!stack.isEmpty()) {
                CompoundTag entry = new CompoundTag();
                entry.putByte("Slot", (byte) i);
                out.add(stack.save(registries, entry));
            }
        }
        return out;
    }

    public static SharedBagData load(CompoundTag tag, HolderLookup.Provider registries) {
        SharedBagData loaded = new SharedBagData();
        readList(tag.getList("Items", Tag.TAG_COMPOUND), loaded.items, registries);
        readList(tag.getList("Armor", Tag.TAG_COMPOUND), loaded.armor, registries);
        readList(tag.getList("Offhand", Tag.TAG_COMPOUND), loaded.offhand, registries);
        readContainer(tag.getList("Ender", Tag.TAG_COMPOUND), loaded.ender, registries);
        loaded.selected = tag.getInt("SelectedItemSlot");
        loaded.seeded = tag.getBoolean("Seeded");
        ListTag absorbedTag = tag.getList("Absorbed", Tag.TAG_STRING);
        for (int i = 0; i < absorbedTag.size(); i++) {
            try {
                loaded.absorbed.add(UUID.fromString(absorbedTag.getString(i)));
            } catch (IllegalArgumentException ignored) {
                // 损坏的 UUID 条目直接跳过，不影响背包本身。
            }
        }
        return loaded;
    }

    private static void readList(ListTag source, NonNullList<ItemStack> target, HolderLookup.Provider registries) {
        for (int i = 0; i < source.size(); i++) {
            CompoundTag entry = source.getCompound(i);
            int slot = entry.getByte("Slot") & 255;
            if (slot >= 0 && slot < target.size()) {
                target.set(slot, ItemStack.parse(registries, entry).orElse(ItemStack.EMPTY));
            }
        }
    }

    public static SharedBagData get(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(SharedBagData::new, SharedBagData::load), ID);
    }
}