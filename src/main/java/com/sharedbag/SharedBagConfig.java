package com.sharedbag;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 极简配置：游戏目录/config/sharedbag.properties。
 */
public final class SharedBagConfig {
    private static final Path FILE = Path.of("config", "sharedbag.properties");
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_PROTECT = "protect_on_death";

    /** 总开关：只有 true 时本模组才真的接管背包/护甲/副手/末影箱/选中槽；false 时与原版行为完全一致。 */
    public static boolean enabled = false;

    /** 游戏内 /compass on|off 刚写进文件、但还没重进世界生效的值；null 表示没有待生效的改动。 */
    public static Boolean pending = null;

    /**
     * 死亡时是否保留共享背包。默认 false = 原版行为：背包/护甲/副手里的东西全部掉在死亡地点并清空，
     * 其他队友的界面同步变空。改成 true 则一人死亡不掉落任何共享物品。
     */
    public static boolean protectOnDeath = false;

    private SharedBagConfig() {
    }

    public static void load() {
        Properties props = new Properties();
        try {
            if (Files.exists(FILE)) {
                try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
            } else {
                writeDefaults(props);
            }
        } catch (IOException e) {
            SharedBagMod.LOGGER.warn("[sharedbag] 读取 config/sharedbag.properties 失败，使用默认配置", e);
        }
        enabled = Boolean.parseBoolean(props.getProperty(KEY_ENABLED, "false").trim());
        protectOnDeath = Boolean.parseBoolean(props.getProperty(KEY_PROTECT, "false").trim());
        pending = null;
    }

    /**
     * 供 /compass on|off 使用：只写回配置文件，故意<b>不</b>改动当前生效的 enabled——
     * 否则本次游戏里新产生的玩家（重生、跨维度会新建 ServerPlayer）会突然被挂到共享列表上，
     * 而老玩家还各用各的，出现半共享的错乱状态。
     */
    public static boolean setEnabled(boolean value) {
        Properties props = new Properties();
        try {
            if (Files.exists(FILE)) {
                try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
            }
            props.setProperty(KEY_ENABLED, Boolean.toString(value));
            if (!props.containsKey(KEY_PROTECT)) {
                props.setProperty(KEY_PROTECT, Boolean.toString(protectOnDeath));
            }
            try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
                props.store(writer, "sharedbag: enabled=true 开启共享背包；protect_on_death=true 死亡不掉落");
            }
            pending = value;
            return true;
        } catch (IOException e) {
            SharedBagMod.LOGGER.warn("[sharedbag] 写入 config/sharedbag.properties 失败", e);
            return false;
        }
    }

    private static void writeDefaults(Properties props) throws IOException {
        Path parent = FILE.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        props.setProperty(KEY_ENABLED, "false");
        props.setProperty(KEY_PROTECT, "false");
        try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
            props.store(writer, "sharedbag: enabled=true 开启共享背包；protect_on_death=true 死亡不掉落");
        }
    }
}