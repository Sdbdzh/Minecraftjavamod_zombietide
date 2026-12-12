package com.enik.zombietide;

import net.minecraftforge.fml.common.Mod;

/**
 * 1.20.1 Forge 移植骨架。
 * <p>当前只验证工具链（ForgeGradle 6 + Java 17 + Forge 47）可用；
 * 真正的尸潮逻辑在 main 分支（NeoForge 1.21.1），按模块逐步移植过来。
 */
@Mod(EnikZombietide.MODID)
public class EnikZombietide {

    public static final String MODID = "enik_zombietide";

    public EnikZombietide() {
        // 骨架构造：能进游戏即说明 ForgeGradle / Java 17 / mods.toml 全部正常
    }
}
