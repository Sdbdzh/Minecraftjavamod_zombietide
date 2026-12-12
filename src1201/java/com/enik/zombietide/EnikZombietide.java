package com.enik.zombietide;

import com.enik.zombietide.attachments.ModAttachments;
import com.enik.zombietide.server.ZombietideServerEvents;
import com.enik.zombietide.sound.ModSounds;
import com.mojang.logging.LogUtils;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartingEvent;
import org.slf4j.Logger;

@Mod(EnikZombietide.MODID)
public class EnikZombietide {
    public static final String MODID = "enik_zombietide";
    public static final Logger LOGGER = LogUtils.getLogger();

    /**
     * 1.20.1 的 Forge 只支持<b>无参</b>构造函数（1.21 的 NeoForge 才注入
     * {@code IEventBus, ModContainer}）。mod bus 从 {@link FMLJavaModLoadingContext} 取。
     */
    public EnikZombietide() {
        LOGGER.info("Initializing {} mod", MODID);

        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        // 1. 注册 Data Attachments（mod bus）
        ModAttachments.register(modEventBus);

        // 1b. 注册定制音效（mod bus）
        ModSounds.register(modEventBus);

        // 2. ModMessages 通过 @EventBusSubscriber 自动注册网络 payload（mod bus）

        // 3. 把**主类自身**注册到游戏总线（v0.1.62 修复 #156）：
        //    onServerStarting 是写在本类里的 @SubscribeEvent 方法，必须手动 register(this)。
        //    而 ZombietideServerEvents 已通过 @EventBusSubscriber 自动注册，不需要也不应该重复注册。
        MinecraftForge.EVENT_BUS.register(this);
        // 客户端事件（按键映射 / 按键输入 / HUD 渲染）一律由 @Mod.EventBusSubscriber(value = Dist.CLIENT)
        // 自动注册。此处绝不能引用客户端类，否则专用服务器加载主类时会把 Minecraft/Screen
        // 拖进 DEDICATED_SERVER 环境，直接导致模组加载失败。
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("{} server starting", MODID);
    }
}
