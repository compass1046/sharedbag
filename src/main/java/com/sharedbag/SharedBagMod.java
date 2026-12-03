package com.sharedbag;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 共享背包：打开总开关（config/sharedbag.properties 的 enabled，或 /compass on）后，
 * 服务端所有玩家的背包（36 格 + 护甲 4 格 + 副手 1 格）、末影箱（27 格）、快捷栏选中槽都只有一份，
 * 全维度共用。开关关闭时本模组完全不介入，行为与原版一致。
 */
@Mod(SharedBagMod.MODID)
public final class SharedBagMod {
    public static final String MODID = "sharedbag";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    public SharedBagMod(IEventBus modEventBus, ModContainer modContainer) {
        SharedBagConfig.load();
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        LOGGER.info("[sharedbag] 共享背包模组已加载（总开关={}，死亡保护={}）", SharedBagConfig.enabled, SharedBagConfig.protectOnDeath);
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        try {
            event.getDispatcher().register(Commands.literal("compass")
                    .requires(source -> source.hasPermission(2))
                    .executes(context -> reportStatus(context.getSource()))
                    .then(Commands.literal("on").executes(context -> toggle(context.getSource(), true)))
                    .then(Commands.literal("off").executes(context -> toggle(context.getSource(), false)))
                    .then(Commands.literal("status").executes(context -> reportStatus(context.getSource()))));
        } catch (RuntimeException e) {
            // 万一别的模组也注册了 /compass，这里不能把整个游戏带崩：只是没法用命令，配置文件和重进世界照常生效。
            LOGGER.warn("[sharedbag] 注册 /compass 命令失败（可能已被其他模组占用），请改用 config/sharedbag.properties 控制开关", e);
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        // 每次进世界重新读一遍配置，这样 /compass on|off 退出到主菜单再进世界就能生效。
        SharedBagConfig.load();
        SharedBagState.install(event.getServer());
    }

    private void onServerStopping(ServerStoppingEvent event) {
        SharedBagState.reset();
    }

    private void onServerTick(ServerTickEvent.Post event) {
        // 共享列表/末影箱是被原地修改的，存档系统不会自动知道它变了，所以每个 tick 标记一次脏数据。
        SharedBagState.markDirty();
        SharedBagState.tickSelection(event.getServer());
    }

    private static int reportStatus(CommandSourceStack source) {
        String state = SharedBagConfig.enabled ? "开启" : "关闭";
        String detail = SharedBagConfig.enabled
                ? "（背包/护甲/副手/末影箱/选中槽全共享，全维度共用，" + (SharedBagConfig.protectOnDeath ? "死亡不掉落" : "死亡全部掉落") + "）"
                : "（本模组不介入，背包与末影箱各人独立）";
        String pendingNote = "";
        Boolean pending = SharedBagConfig.pending;
        if (pending != null && pending != SharedBagConfig.enabled) {
            pendingNote = "；配置已写入 " + (pending ? "开启" : "关闭") + "，退出到主菜单再进世界后生效";
        } else if (pending != null) {
            pendingNote = "；当前已经是该状态，无需改动";
        }
        String message = "共享背包总开关：" + state + detail + pendingNote;
        source.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private static int toggle(CommandSourceStack source, boolean value) {
        boolean alreadyThisState = SharedBagConfig.enabled == value;
        boolean written = SharedBagConfig.setEnabled(value);
        String action = value ? "开启" : "关闭";
        if (!written) {
            source.sendFailure(Component.literal("写入 config/sharedbag.properties 失败，请手动修改该文件"));
            return 0;
        }
        String message = alreadyThisState
                ? "当前已经是" + action + "状态，配置未变化"
                : "已把配置改为" + action + "：退出到主菜单，再重新进入世界后生效";
        source.sendSuccess(() -> Component.literal(message), true);
        LOGGER.info("[sharedbag] 总开关配置被 {} 改为 {}（重进世界后生效）", source.getTextName(), value);
        return 1;
    }
}