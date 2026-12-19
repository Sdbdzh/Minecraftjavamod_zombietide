package com.enik.zombietide.client;

import com.enik.zombietide.EnikZombietide;
import com.enik.zombietide.config.ConfigManager;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/**
 * 客户端事件：按键映射、打开设置界面、HUD 渲染。
 * <p>
 * {@link #OPEN_SETTINGS_KEY} 为包级可见（package-private）{@code static} 字段（非 final、非 public），
 * 由同包的 {@link ZombietideClientModEvents} 在 mod bus 阶段赋值，
 * 避免 NeoForge 在早期初始化阶段自动发现并重复注册。按键映射仅在
 * {@link ZombietideClientModEvents#onRegisterKeyMappings} 中通过 {@code event.register()} 注册一次。
 * <p><b>注意</b>：本类只能通过 {@code @EventBusSubscriber(value = Dist.CLIENT)} 注册，
 * 绝不能在 {@code EnikZombietide} 构造函数里直接引用——否则专用服务器加载主类时
 * 会把 {@code Minecraft}/{@code Screen} 等客户端类一起拖进来，直接崩服。
 */
@EventBusSubscriber(modid = EnikZombietide.MODID, value = Dist.CLIENT)
public class ZombietideClientEvents {

    /** 模组设置按键（包级可见，供 ZombietideClientModEvents 在 mod bus 阶段赋值） */
    static KeyMapping OPEN_SETTINGS_KEY;

    /** 获取模组设置按键映射 */
    public static KeyMapping getOpenSettingsKey() {
        return OPEN_SETTINGS_KEY;
    }

    /**
     * 【v0.2.139】登录/重进世界时清空上一局的服务端同步缓存。
     * <p>此前只在 LoggingOut 清；但单人游戏「存档 → 主菜单 → 再进」不一定触发 LoggingOut，
     * 客户端 static Map 残留上一局的 waveActive=true → DAY X 一直红，
     * 直到服务端下发新值或执行 /zombietide debug clear 才恢复。
     * <p>清空后服务端登录时会下发权威状态（onPlayerLoggedIn → syncPlayerHudState），
     * 短暂空窗显示 DAY -- 属正常。
     */
    @SubscribeEvent
    public static void onLoggingIn(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) {
        clearWorldSyncedState(false);
        notifyUnboundOpenSettingsKey();
    }

    /**
     * 【v0.2.218】进世界后检查「打开尸潮设置」快捷键是否已绑定；没绑就在聊天栏提示。
     * <p>不是一次性提示：只要仍未绑定，每次进世界（LoggingIn）都会提示一次；绑上后不再提示。
     * 文案键 {@code zombietide.chat.bind_hint}（zh/en）。
     */
    private static void notifyUnboundOpenSettingsKey() {
        KeyMapping key = OPEN_SETTINGS_KEY;
        if (key == null || !key.isUnbound()) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        minecraft.player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("zombietide.chat.bind_hint"), false);
    }

    /**
     * 【v0.2.139】重生/跨维度切换（Clone 事件）清空**尸潮同步 Map**，避免残留状态。
     * <p>【v0.2.164 修 #321】但**保留会话级状态**（服务端配置缓存 / 信息面板开关）：
     * 换维度不改变世界级配置，而服务端只在登录时广播配置（Clone 不重发）。
     * 旧实现一并清掉 → 设置页退化成默认配置，改任一项都会覆盖存档配置。
     */
    @SubscribeEvent
    public static void onClone(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.Clone event) {
        clearWorldSyncedState(true);
    }

    /** @param keepSessionState true = 重生/跨维度：保留配置缓存与面板开关（见 onClone 说明） */
    private static void clearWorldSyncedState(boolean keepSessionState) {
        ZombietideHud.clearAllSynced(!keepSessionState);
        ZombietideAtmosphere.reset();
        com.enik.zombietide.network.ClientPermission.reset();
    }

    /**
     * 断线时清空 HUD 的服务端同步缓存（v0.1.60 修复 #123）。
     * <p>否则退出存档后进入「没装本模组」的服务器，左上角仍显示上一局的 DAY X。
     */
    @SubscribeEvent
    public static void onLoggingOut(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        clearWorldSyncedState(false);
    }

    /** 按键输入：按下设置键时，仅在游戏内打开模组设置界面（game bus）；防止重复打开多个设置界面
     * 不在聊天输入、游戏设置、或其它界面打开时触发
     */
    @SubscribeEvent
    public static void onKeyInput(InputEvent.Key event) {
        // 【v0.2.162 修 #313】必须只看 GLFW_PRESS：InputEvent.Key 在 PRESS/RELEASE/REPEAT
        // 三种 action 下都会触发，而 KeyMapping.matches 只比键码+扫描码、不区分 action。
        // 旧实现长按设置键会持续收到 GLFW_REPEAT → 按 Esc/完成关闭界面后立刻又被打开。
        if (event.getAction() != org.lwjgl.glfw.GLFW.GLFW_PRESS) return;
        if (OPEN_SETTINGS_KEY != null && OPEN_SETTINGS_KEY.matches(event.getKey(), event.getScanCode())) {
            Minecraft minecraft = Minecraft.getInstance();
            // 只有在游戏内且没有打开任何界面时才打开设置
            // 排除：聊天界面、游戏设置界面、暂停菜单、其它自定义界面
            if (minecraft.player != null && minecraft.level != null &&
                minecraft.screen == null) {
                // 从 ConfigManager 获取当前配置
                com.enik.zombietide.config.ZombietideConfig currentConfig = com.enik.zombietide.config.ConfigManager.getClientConfig();
                minecraft.setScreen(new ZombietideSettingsScreen(null, currentConfig));
            }
        }
    }

    /** HUD 渲染：在 GUI 绘制完成后绘制尸潮天数信息（game bus） */
    @SubscribeEvent
    public static void onRenderHud(RenderGuiEvent.Post event) {
        ZombietideHud.render(event.getGuiGraphics(), Minecraft.getInstance());
    }
}